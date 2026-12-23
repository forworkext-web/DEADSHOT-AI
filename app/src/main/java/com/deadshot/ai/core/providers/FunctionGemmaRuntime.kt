package com.deadshot.ai.core.providers

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import com.arm.aichat.isModelLoaded
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Sole on-device FunctionGemma 270M runtime and local Master Brain. */
class FunctionGemmaRuntime private constructor(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("deadshot_functiongemma_master", Context.MODE_PRIVATE)
    private val legacyPrefs = app.getSharedPreferences("deadshot_local_model", Context.MODE_PRIVATE)
    private val dir = File(app.filesDir, "models").apply {
        if (!exists() && !mkdirs()) throw IOException("Could not create private model storage.")
    }
    private val fileMutex = Mutex()
    private val engineMutex = Mutex()
    @Volatile private var nativeInitialized = false
    @Volatile private var legacyCleanupError: String? = null
    // Keep readiness probes side-effect free: Chat health checks must not create
    // the native engine merely by reading isModelLoaded/failureMessage.
    private val engineDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AiChat.getInferenceEngine(app)
    }
    private val engine: InferenceEngine get() = engineDelegate.value

    init {
        // Remove known Qwen text/projector files and retire the old Qwen selection.
        // Migration archives remain untouched; this only clears obsolete app-private artifacts.
        dir.listFiles()?.filter {
            it.name.startsWith("qwen3.5-2b", ignoreCase = true) ||
                it.name.startsWith("mmproj-Qwen3.5-2B", ignoreCase = true)
        }?.forEach { legacyFile ->
            if (legacyFile.exists() && !legacyFile.delete()) {
                legacyCleanupError = "Could not remove the obsolete Qwen model artifact: ${legacyFile.name}"
            }
        }
        val oldId = legacyPrefs.getString("selected_model_id", null)
        val oldPath = legacyPrefs.getString("selected_model_path", null).orEmpty()
        val oldName = legacyPrefs.getString("selected_model_display_name", null).orEmpty()
        val isOldQwenSelection = oldId == "qwen35" ||
            oldPath.startsWith("qwen3.5-2b", ignoreCase = true) ||
            oldName.contains("qwen", ignoreCase = true)
        if (isOldQwenSelection) {
            if (oldName.contains("qwen", ignoreCase = true) && oldPath.isNotBlank()) {
                val legacySelectedFile = File(dir, oldPath)
                if (legacySelectedFile.exists() && !legacySelectedFile.delete()) {
                    legacyCleanupError = "Could not remove the selected legacy Qwen model file."
                }
            }
            val cleared = legacyPrefs.edit()
                .remove("selected_model_path")
                .remove("selected_model_id")
                .remove("selected_projector_path")
                .remove("selected_projector_verified_sha256")
                .remove("selected_model_display_name")
                .commit()
            if (!cleared) legacyCleanupError = "Could not retire the old Qwen model selection."
        }
    }

    val state: StateFlow<InferenceEngine.State> get() = engine.state
    /** Safe diagnostic snapshot that never instantiates the native engine. */
    val nativeEngineStateName: String
        get() = if (engineDelegate.isInitialized()) {
            engine.state.value::class.simpleName ?: "LOCAL ENGINE"
        } else {
            "NOT INITIALIZED"
        }
    val isModelLoaded: Boolean
        get() = engineDelegate.isInitialized() &&
            engine.state.value.isModelLoaded &&
            prefs.getString(KEY_MODEL_ID, null) == MODEL_ID
    val isFunctionGemmaLoaded: Boolean get() = isModelLoaded
    val failureMessage: String?
        get() = if (!engineDelegate.isInitialized()) null
        else (engine.state.value as? InferenceEngine.State.Error)?.exception?.let { error ->
            listOfNotNull(error.message, error.cause?.message)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" → ")
                .ifBlank { error::class.simpleName ?: "Unknown native inference error" }
        }
    val selectedModelId: String? get() = prefs.getString(KEY_MODEL_ID, null)
    val selectedModel: File? get() = prefs.getString(KEY_MODEL_PATH, null)
        ?.let { File(dir, it) }?.takeIf { it.isFile && it.length() > 0L }
    val selectedModelDisplayName: String get() =
        prefs.getString(KEY_MODEL_NAME, null) ?: selectedModel?.name ?: "FunctionGemma not installed"
    val isFunctionGemmaInstalled: Boolean get() =
        selectedModelId == MODEL_ID && selectedModel?.let {
            it.name == MODEL_FILE && it.length() == EXPECTED_SIZE
        } == true

    /** Resumable bounded download; only the pinned SHA-256 release is accepted. */
    suspend fun downloadFunctionGemmaMasterBrain(): File =
        fileMutex.withLock { withContext(Dispatchers.IO) {
            legacyCleanupError?.let { throw IOException(it) }
            val destination = File(dir, MODEL_FILE)
            if (destination.isFile && destination.length() == EXPECTED_SIZE &&
                sha256(destination).equals(MODEL_SHA256, true)
            ) {
                saveSelection(destination)
                return@withContext destination
            }
            require(StatFs(dir.absolutePath).availableBytes >= EXPECTED_SIZE + MINIMUM_FREE_BYTES) {
                "Not enough storage for FunctionGemma. Keep at least 600 MB free, then retry."
            }
            val partial = File(dir, "$MODEL_FILE.part")
            if (partial.length() > EXPECTED_SIZE) partial.delete()
            var connection: HttpURLConnection? = null
            try {
                val offset = partial.length()
                connection = (URL(DOWNLOAD_URL).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    setRequestProperty("Accept-Encoding", "identity")
                    setRequestProperty("User-Agent", "DEADSHOT-AI-Android/1.0")
                    if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
                }
                val code = connection.responseCode
                require(code == HttpURLConnection.HTTP_OK || code == HttpURLConnection.HTTP_PARTIAL) {
                    "FunctionGemma download server returned HTTP $code."
                }
                val append = offset > 0L && code == HttpURLConnection.HTTP_PARTIAL
                if (offset > 0L && !append) partial.delete()
                val start = if (append) offset else 0L
                if (append) {
                    val range = connection.getHeaderField("Content-Range").orEmpty()
                    require(range.startsWith("bytes $start-") && range.endsWith("/$EXPECTED_SIZE")) {
                        "The download server returned an invalid resume range. Retry the download."
                    }
                }
                connection.inputStream.buffered().use { input ->
                    FileOutputStream(partial, append).buffered(256 * 1024).use { output ->
                        val buffer = ByteArray(COPY_BUFFER_BYTES)
                        var total = start
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            require(total <= EXPECTED_SIZE) { "FunctionGemma download exceeded its pinned size limit." }
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }
                require(partial.length() == EXPECTED_SIZE) {
                    "FunctionGemma download is incomplete (${partial.length()} of $EXPECTED_SIZE bytes). Retry to resume."
                }
                validateGguf(partial)
                if (!sha256(partial).equals(MODEL_SHA256, true)) {
                    partial.delete()
                    throw IOException("FunctionGemma SHA-256 verification failed. The rejected file was deleted.")
                }
                engineMutex.withLock {
                    if (engine.state.value.isModelLoaded) engine.cleanUp()
                    val backup = File(dir, "$MODEL_FILE.previous")
                    if (backup.exists() && !backup.delete()) throw IOException("Could not clear the previous model backup.")
                    val hadPrevious = destination.exists()
                    if (hadPrevious && !destination.renameTo(backup)) throw IOException("Could not protect the previous model.")
                    try {
                        if (!partial.renameTo(destination)) throw IOException("Could not install verified FunctionGemma.")
                        saveSelection(destination)
                    } catch (error: Throwable) {
                        destination.delete()
                        if (hadPrevious && !backup.renameTo(destination)) {
                            throw IOException("Installation failed and the previous model could not be restored.", error)
                        }
                        throw error
                    }
                    backup.delete()
                }
                destination
            } finally {
                connection?.disconnect()
            }
        } }

    suspend fun loadSelectedModel() = fileMutex.withLock { engineMutex.withLock {
        withContext(Dispatchers.IO) {
            legacyCleanupError?.let { throw IOException(it) }
            val model = selectedModel ?: throw IllegalStateException(
                "Download FunctionGemma 270M before loading the local Master Brain."
            )
            require(selectedModelId == MODEL_ID && model.name == MODEL_FILE && model.length() == EXPECTED_SIZE) {
                "The selected file is not the pinned FunctionGemma model. Download it again from Security."
            }
            validateGguf(model)
            require(sha256(model).equals(MODEL_SHA256, true)) {
                "FunctionGemma failed SHA-256 verification. Download it again from Security."
            }
            if (engine.state.value.isModelLoaded) engine.cleanUp()
            val manager = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
            val required = LocalModelMemoryBudget.requiredRamBytes(model.length())
            require(memory.availMem >= required) {
                "FunctionGemma needs about ${required / MIB} MB free RAM; Android reports ${memory.availMem / MIB} MB. Close background apps and refresh RAM."
            }
            var initialized = withTimeout(45_000L) {
                engine.state.first { it is InferenceEngine.State.Initialized || it is InferenceEngine.State.Error }
            }
            if (initialized is InferenceEngine.State.Error) {
                if (!nativeInitialized) {
                    throw IllegalStateException("Native llama.cpp initialization failed.", initialized.exception)
                }
                // A previous model-load error can be reset safely only after the native backend
                // has already initialized successfully. An initialization error is never masked.
                engine.cleanUp()
                initialized = engine.state.value
            }
            check(initialized is InferenceEngine.State.Initialized) {
                "Native inference engine is not initialized; current state is ${initialized::class.simpleName}."
            }
            nativeInitialized = true
            prepareModel(model)
        }
    } }

    suspend fun unloadModel() = engineMutex.withLock { withContext(Dispatchers.IO) {
        if (engine.state.value.isModelLoaded) engine.cleanUp()
    } }

    suspend fun generate(prompt: String, maxTokens: Int = DEFAULT_OUTPUT_TOKENS): String =
        engineMutex.withLock { withContext(Dispatchers.IO) {
            require(prompt.isNotBlank()) { "Local prompt cannot be blank." }
            require(prompt.length <= MAX_PROMPT_CHARS) {
                "This request exceeds FunctionGemma's compact on-device context budget. Shorten the request or split it into steps."
            }
            check(isModelLoaded) { "FunctionGemma Master Brain is not loaded." }
            val model = selectedModel ?: throw IllegalStateException("Verified FunctionGemma model file is missing.")
            try {
                collectGeneration(prompt, maxTokens)
            } catch (firstError: Exception) {
                // A native decode/runtime error can leave llama.cpp in Error state. Reset and
                // reload the verified model once, then retry the same request exactly once.
                if (!nativeInitialized || engine.state.value !is InferenceEngine.State.Error) throw firstError
                engine.cleanUp()
                validateGguf(model)
                require(sha256(model).equals(MODEL_SHA256, true)) {
                    "FunctionGemma failed SHA-256 verification during recovery."
                }
                prepareModel(model)
                try {
                    collectGeneration(prompt, maxTokens)
                } catch (retryError: Exception) {
                    throw IOException(
                        "FunctionGemma failed after one automatic native recovery attempt: ${retryError.message ?: "inference error"}",
                        retryError
                    )
                }
            }
        } }

    private suspend fun prepareModel(model: File) {
        engine.loadModel(model.absolutePath)
        engine.setSystemPrompt(
            """You are a model that can do function calling with the following functions.
You are DEADSHOT's on-device function router. Understand Bengali and English requests.
For simple conversation, reply briefly in the same language. For local catalogue lookup, use only lookup_local_capabilities.
Never claim a function or device action has executed. The Android host is the only executor and enforces its approval policy.
<start_function_declaration>declaration:lookup_local_capabilities{description:<escape>Search the registered DEADSHOT backend capability catalogue. This is a read-only lookup and never executes a skill.<escape>,parameters:{properties:{query:{description:<escape>A short Bengali or English query for a capability to find.<escape>,type:<escape>STRING<escape>}},required:[<escape>query<escape>],type:<escape>OBJECT<escape>}}<end_function_declaration>"""
        )
    }

    private suspend fun collectGeneration(prompt: String, maxTokens: Int): String {
        val output = StringBuilder()
        withTimeout(GENERATION_TIMEOUT_MS) {
            engine.sendUserPrompt(prompt, maxTokens.coerceIn(32, DEFAULT_OUTPUT_TOKENS))
                .collect { output.append(it) }
        }
        return output.toString().trim()
    }

    fun modelName(): String = selectedModelDisplayName

    private fun saveSelection(file: File) {
        if (!prefs.edit()
                .putString(KEY_MODEL_ID, MODEL_ID)
                .putString(KEY_MODEL_PATH, file.name)
                .putString(KEY_MODEL_NAME, "FunctionGemma 270M Instruct · Q8_0")
                .commit()
        ) throw IOException("FunctionGemma is verified, but its Master Brain selection could not be saved.")
    }

    private fun validateGguf(file: File) {
        require(file.isFile && file.length() == EXPECTED_SIZE) { "FunctionGemma file size does not match the pinned release." }
        val magic = ByteArray(4)
        FileInputStream(file).use {
            require(it.read(magic) == 4 && String(magic, Charsets.US_ASCII) == "GGUF") {
                "The selected file does not have a valid GGUF header."
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered().use { input ->
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val KEY_MODEL_ID = "master_model_id"
        private const val KEY_MODEL_PATH = "master_model_path"
        private const val KEY_MODEL_NAME = "master_model_name"
        private const val MODEL_ID = "functiongemma270m"
        private const val MODEL_FILE = "functiongemma-270m-it-q8_0.gguf"
        private const val DOWNLOAD_URL =
            "https://huggingface.co/ggml-org/functiongemma-270m-it-GGUF/resolve/431053ca8d1ee5a7150e27ddae4aea27b4a6c797/functiongemma-270m-it-q8_0.gguf"
        private const val MODEL_SHA256 = "83940d4dd9676710856f43523bed096164a595a96f6b34771610a03937de5270"
        private const val EXPECTED_SIZE = 291_557_792L
        private const val MINIMUM_FREE_BYTES = 600L * 1024L * 1024L
        private const val COPY_BUFFER_BYTES = 128 * 1024
        private const val MAX_PROMPT_CHARS = 850
        private const val DEFAULT_OUTPUT_TOKENS = 128
        private const val GENERATION_TIMEOUT_MS = 90_000L
        private const val MIB = 1024L * 1024L

        @Volatile private var instance: FunctionGemmaRuntime? = null
        fun getInstance(context: Context): FunctionGemmaRuntime =
            instance ?: synchronized(this) {
                instance ?: FunctionGemmaRuntime(context).also { instance = it }
            }
    }
}
