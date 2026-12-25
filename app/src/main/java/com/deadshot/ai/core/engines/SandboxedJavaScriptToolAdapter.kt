package com.deadshot.ai.core.engines

import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextAction
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Function
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A repository becomes callable only when it ships an explicit DEADSHOT tool
 * manifest and a self-contained JavaScript entrypoint. The entrypoint executes
 * in Rhino's safe standard scope: no Java classes, filesystem, sockets, Android
 * context, Node globals, or host callbacks are exposed.
 */
data class GitHubToolRuntimeManifest(
    val capability: String,
    val entrypoint: String,
    val functionName: String,
    val description: String
)

data class GitHubToolRuntimeResult(
    val repository: String,
    val capability: String,
    val outputJson: String
)

class SandboxedJavaScriptToolAdapter(
    private val maxInstructions: Int = DEFAULT_MAX_INSTRUCTIONS
) {
    init {
        require(maxInstructions in 10_000..1_000_000)
    }

    fun inspect(bundleDirectory: File): GitHubToolRuntimeManifest? = runCatching {
        val root = bundleDirectory.canonicalFile
        require(root.isDirectory)
        val manifestFile = File(root, MANIFEST_NAME).canonicalFile
        require(manifestFile.parentFile == root && manifestFile.isFile)
        require(manifestFile.length() in 2..MAX_MANIFEST_BYTES)
        val json = JSONObject(manifestFile.readText(Charsets.UTF_8))
        require(json.optInt("schemaVersion", 0) == 1)
        require(json.optString("runtime") == RUNTIME_ID)
        val capability = json.getString("capability")
        require(CAPABILITY.matches(capability))
        val entrypoint = json.getString("entrypoint")
        require(ENTRYPOINT.matches(entrypoint) && !entrypoint.split('/').any { it == ".." })
        val functionName = json.optString("function", DEFAULT_FUNCTION)
        require(IDENTIFIER.matches(functionName))
        val description = json.optString("description").take(300)
        val sourceFile = File(root, entrypoint).canonicalFile
        require(sourceFile.toPath().startsWith(root.toPath()) && sourceFile.isFile)
        require(sourceFile.length() in 1..MAX_SOURCE_BYTES)
        val source = sourceFile.readText(Charsets.UTF_8)
        require(!FORBIDDEN_HOST_API.containsMatchIn(source)) {
            "JavaScript entrypoint requests unsupported Node, module or host APIs."
        }
        boundedFactory().call(ContextAction { cx ->
            cx.compileString(source, entrypoint, 1, null)
            null
        })
        GitHubToolRuntimeManifest(capability, entrypoint, functionName, description)
    }.getOrNull()

    fun execute(
        bundleDirectory: File,
        manifest: GitHubToolRuntimeManifest,
        inputJson: String
    ): String {
        require(inputJson.toByteArray(Charsets.UTF_8).size <= MAX_INPUT_BYTES) {
            "Tool input exceeds the sandbox limit."
        }
        require(isJson(inputJson)) { "Tool input must be valid JSON." }
        val root = bundleDirectory.canonicalFile
        val sourceFile = File(root, manifest.entrypoint).canonicalFile
        require(sourceFile.toPath().startsWith(root.toPath()) && sourceFile.isFile)
        val source = sourceFile.readText(Charsets.UTF_8)
        require(source.length <= MAX_SOURCE_BYTES)
        val output = boundedFactory().call(ContextAction { cx ->
            val scope: Scriptable = cx.initSafeStandardObjects()
            cx.evaluateString(scope, source, manifest.entrypoint, 1, null)
            val callable = ScriptableObject.getProperty(scope, manifest.functionName)
            require(callable is Function) {
                "Tool entrypoint must define function ${manifest.functionName}(inputJson)."
            }
            val result = (callable as Function).call(cx, scope, scope, arrayOf<Any>(inputJson))
            Context.toString(result)
        })
        require(output.toByteArray(Charsets.UTF_8).size in 1..MAX_OUTPUT_BYTES) {
            "Tool output is empty or exceeds the sandbox limit."
        }
        require(isJson(output)) { "Sandboxed tool returned invalid JSON." }
        return output
    }

    private fun boundedFactory(): ContextFactory {
        var observedInstructions = 0
        return object : ContextFactory() {
            override fun makeContext(): Context = super.makeContext().apply {
                optimizationLevel = -1
                languageVersion = Context.VERSION_ES6
                instructionObserverThreshold = INSTRUCTION_QUANTUM
                classShutter = ClassShutter { false }
            }

            override fun observeInstructionCount(cx: Context, instructionCount: Int) {
                observedInstructions += instructionCount
                if (observedInstructions > maxInstructions) {
                    throw IllegalStateException("JavaScript tool exceeded its sandbox instruction budget.")
                }
            }
        }
    }

    private fun isJson(value: String): Boolean = runCatching {
        val trimmed = value.trim()
        if (trimmed.startsWith("{")) JSONObject(trimmed) else JSONArray(trimmed)
    }.isSuccess

    companion object {
        const val RUNTIME_ID = "javascript-sandbox"
        const val MANIFEST_NAME = "deadshot-tool.json"
        const val DEFAULT_FUNCTION = "deadshotTool"
        const val MAX_MANIFEST_BYTES = 16 * 1024L
        const val MAX_SOURCE_BYTES = 512 * 1024L
        const val MAX_INPUT_BYTES = 64 * 1024
        const val MAX_OUTPUT_BYTES = 256 * 1024
        const val DEFAULT_MAX_INSTRUCTIONS = 250_000
        private const val INSTRUCTION_QUANTUM = 10_000
        private val CAPABILITY = Regex("^github\\.[a-z0-9_]{2,40}$")
        private val ENTRYPOINT = Regex("^[A-Za-z0-9._/-]{1,128}\\.js$")
        private val IDENTIFIER = Regex("^[A-Za-z_$][A-Za-z0-9_$]{0,63}$")
        private val FORBIDDEN_HOST_API = Regex(
            "(?i)\\b(?:require|process|Buffer|Packages|JavaAdapter|import|export|fetch|XMLHttpRequest|WebSocket)\\b"
        )
    }
}
