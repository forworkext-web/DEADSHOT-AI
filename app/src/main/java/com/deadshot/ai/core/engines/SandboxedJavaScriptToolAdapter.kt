package com.deadshot.ai.core.engines

import android.content.Context
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.JavaScriptSandbox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class GitHubToolRuntimeManifest(
    val capability: String,
    val entrypoint: String,
    val functionName: String,
    val description: String
)

/** Pure manifest parser; it never executes repository code. */
object GitHubToolRuntimeManifestParser {
    fun parse(bundleDirectory: File): GitHubToolRuntimeManifest? = runCatching {
        val root = bundleDirectory.canonicalFile
        require(root.isDirectory)
        val manifestFile = File(root, SandboxedJavaScriptToolAdapter.MANIFEST_NAME).canonicalFile
        require(manifestFile.parentFile == root && manifestFile.isFile)
        require(manifestFile.length() in 2..SandboxedJavaScriptToolAdapter.MAX_MANIFEST_BYTES)
        val json = JSONObject(manifestFile.readText(Charsets.UTF_8))
        require(json.optInt("schemaVersion", 0) == 1)
        require(json.optString("runtime") == SandboxedJavaScriptToolAdapter.RUNTIME_ID)
        val capability = json.getString("capability")
        require(CAPABILITY.matches(capability))
        val entrypoint = json.getString("entrypoint")
        require(ENTRYPOINT.matches(entrypoint) && !entrypoint.split('/').any { it == ".." })
        val functionName = json.optString("function", SandboxedJavaScriptToolAdapter.DEFAULT_FUNCTION)
        require(IDENTIFIER.matches(functionName))
        val description = json.optString("description").take(300)
        val sourceFile = File(root, entrypoint).canonicalFile
        require(sourceFile.toPath().startsWith(root.toPath()) && sourceFile.isFile)
        require(sourceFile.length() in 1..SandboxedJavaScriptToolAdapter.MAX_SOURCE_BYTES)
        GitHubToolRuntimeManifest(capability, entrypoint, functionName, description)
    }.getOrNull()

    private val CAPABILITY = Regex("^github\\.[a-z0-9_]{2,40}$")
    private val ENTRYPOINT = Regex("^[A-Za-z0-9._/-]{1,128}\\.js$")
    private val IDENTIFIER = Regex("^[A-Za-z_$][A-Za-z0-9_$]{0,63}$")
}

/**
 * Executes an approved, self-contained JavaScript tool in AndroidX's
 * out-of-process JavaScriptSandbox. The isolate receives only source and JSON
 * input strings: no app Context, Java objects, files, sockets or native bridge.
 *
 * The sandbox is created and closed for each call. A process-wide mutex enforces
 * the AndroidX legacy API's one-sandbox-at-a-time contract. Heap, evaluation,
 * input and output limits fail closed on unsupported WebView implementations.
 */
class SandboxedJavaScriptToolAdapter(context: Context) {
    private val appContext = context.applicationContext

    suspend fun inspect(bundleDirectory: File): GitHubToolRuntimeManifest? {
        val manifest = GitHubToolRuntimeManifestParser.parse(bundleDirectory) ?: return null
        return try {
            val source = readSource(bundleDirectory, manifest)
            val expression = source + "\n;typeof " + manifest.functionName
            val result = evaluateIsolated(expression)
            if (result == "function") manifest else null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    suspend fun execute(
        bundleDirectory: File,
        manifest: GitHubToolRuntimeManifest,
        inputJson: String
    ): String = withContext(Dispatchers.IO) {
        require(inputJson.toByteArray(Charsets.UTF_8).size in 1..MAX_INPUT_BYTES) {
            "Tool input is empty or exceeds the sandbox limit."
        }
        require(isJson(inputJson)) { "Tool input must be valid JSON." }
        val source = readSource(bundleDirectory, manifest)
        // JSONObject.quote creates a JavaScript-safe string literal. The tool
        // receives parsed JSON, not a host object or a reference to app memory.
        val inputLiteral = JSONObject.quote(inputJson)
        val expression = source +
            "\n;JSON.stringify((function(){var __input=JSON.parse(" + inputLiteral + ");" +
            "var __result=" + manifest.functionName + "(__input);" +
            "return __result;})())"
        val output = evaluateIsolated(expression)
        require(output.toByteArray(Charsets.UTF_8).size in 1..MAX_OUTPUT_BYTES) {
            "Tool output is empty or exceeds the sandbox limit."
        }
        require(isJson(output)) { "Sandboxed tool returned invalid JSON." }
        output
    }

    private fun readSource(bundleDirectory: File, manifest: GitHubToolRuntimeManifest): String {
        val root = bundleDirectory.canonicalFile
        val sourceFile = File(root, manifest.entrypoint).canonicalFile
        require(sourceFile.toPath().startsWith(root.toPath()) && sourceFile.isFile)
        require(sourceFile.length() in 1..MAX_SOURCE_BYTES)
        return sourceFile.readText(Charsets.UTF_8)
    }

    private suspend fun evaluateIsolated(code: String): String = sandboxMutex.withLock {
        withContext(Dispatchers.IO) {
            require(JavaScriptSandbox.isSupported()) {
                "This device's WebView does not support AndroidX JavaScriptSandbox; the tool remains inactive."
            }
            val sandbox = JavaScriptSandbox.createConnectedInstanceAsync(appContext)
                .get(SANDBOX_START_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            try {
                require(sandbox.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE)) {
                    "The WebView sandbox does not expose an enforceable JavaScript heap limit."
                }
                val parameters = IsolateStartupParameters().apply {
                    setMaxHeapSizeBytes(MAX_HEAP_BYTES)
                    if (sandbox.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT)) {
                        setMaxEvaluationReturnSizeBytes(MAX_OUTPUT_BYTES)
                    }
                }
                val isolate = sandbox.createIsolate(parameters)
                try {
                    isolate.evaluateJavaScriptAsync(code).get(EVALUATION_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                } finally {
                    isolate.close()
                }
            } finally {
                // Closing the dedicated legacy sandbox process terminates any
                // pending evaluation even if the WebView lacks isolate termination.
                sandbox.close()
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
        private const val MAX_HEAP_BYTES = 32L * 1024L * 1024L
        private const val SANDBOX_START_TIMEOUT_SECONDS = 8L
        private const val EVALUATION_TIMEOUT_SECONDS = 5L
        private val sandboxMutex = Mutex()
    }
}
