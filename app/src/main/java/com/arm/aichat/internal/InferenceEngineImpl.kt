package com.arm.aichat.internal

import android.content.Context
import android.util.Log
import com.arm.aichat.InferenceEngine
import com.arm.aichat.internal.InferenceEngineImpl.Companion.getInstance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * JNI wrapper for the llama.cpp library providing Android-friendly access to large language models.
 *
 * This class implements a singleton pattern for managing the lifecycle of a single LLM instance.
 * All operations are executed on a dedicated single-threaded dispatcher to ensure thread safety
 * with the underlying C++ native code.
 *
 * The typical usage flow is:
 * 1. Get instance via [getInstance]
 * 2. Load a model with [loadModel]
 * 3. Send prompts with [sendUserPrompt]
 * 4. Generate responses as token streams
 * 5. Perform [cleanUp] when done with a model
 * 6. Properly [destroy] when completely done
 *
 * State transitions are managed automatically and validated at each operation.
 *
 * @see ai_chat.cpp for the native implementation details
 */
internal class InferenceEngineImpl private constructor(
    private val nativeLibDir: String
) : InferenceEngine {

    companion object {
        private val TAG = InferenceEngineImpl::class.java.simpleName

        @Volatile
        private var instance: InferenceEngine? = null

        /**
         * Create or obtain [InferenceEngineImpl]'s single instance.
         *
         * @param Context for obtaining native library directory
         * @throws IllegalArgumentException if native library path is invalid
         * @throws UnsatisfiedLinkError if library failed to load
         */
        internal fun getInstance(context: Context) =
            instance ?: synchronized(this) {
                val nativeLibDir = context.applicationInfo.nativeLibraryDir
                require(nativeLibDir.isNotBlank()) { "Expected a valid native library path!" }

                try {
                    Log.i(TAG, "Instantiating InferenceEngineImpl,,,")
                    InferenceEngineImpl(nativeLibDir).also { instance = it }
                } catch (e: UnsatisfiedLinkError) {
                    Log.e(TAG, "Failed to load native library from $nativeLibDir", e)
                    throw e
                }
            }
    }

    /**
     * JNI methods
     * @see ai_chat.cpp
     */
    private external fun init(nativeLibDir: String): Int

    private external fun load(modelPath: String): Int

    private external fun lastNativeError(): String

    private external fun prepare(contextTokens: Int): Int

    private external fun systemInfo(): String

    private external fun benchModel(pp: Int, tg: Int, pl: Int, nr: Int): String

    private external fun processSystemPrompt(systemPrompt: String): Int

    private external fun processUserPrompt(userPrompt: String, predictLength: Int): Int

    private external fun nativeCountPromptTokens(userPrompt: String): Int

    private external fun nativeAvailablePromptTokens(predictLength: Int): Int

    private external fun generateNextToken(): String?

    private external fun unload()

    private external fun shutdown()

    private val _state =
        MutableStateFlow<InferenceEngine.State>(InferenceEngine.State.Uninitialized)
    override val state: StateFlow<InferenceEngine.State> = _state.asStateFlow()

    private var _readyForSystemPrompt = false
    @Volatile private var _nativeLibraryLoaded = false
    @Volatile private var _nativeBackendInitialized = false
    @Volatile
    private var _cancelGeneration = false

    /**
     * Single-threaded coroutine dispatcher & scope for LLama asynchronous operations
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val llamaDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val llamaScope = CoroutineScope(llamaDispatcher + SupervisorJob())

    init {
        llamaScope.launch {
            try {
                check(_state.value is InferenceEngine.State.Uninitialized) {
                    "Cannot load native library in ${_state.value.javaClass.simpleName}!"
                }
                _state.value = InferenceEngine.State.Initializing
                Log.i(TAG, "Loading native library...")
                System.loadLibrary("ai-chat")
                _nativeLibraryLoaded = true
                val backendResult = init(nativeLibDir)
                if (backendResult != 0) {
                    val nativeDetail = runCatching { lastNativeError().trim() }
                        .getOrDefault("")
                        .takeLast(1800)
                    throw IllegalStateException(
                        "GGML backend initialization failed (native code $backendResult)." +
                            if (nativeDetail.isNotBlank()) " $nativeDetail"
                            else " No dynamic CPU backend was registered. Check extracted arm64-v8a libraries."
                    )
                }
                _nativeBackendInitialized = true
                _state.value = InferenceEngine.State.Initialized
                Log.i(TAG, "Native library loaded! System info: \n${systemInfo()}")

            } catch (e: Throwable) {
                val reported = e as? Exception
                    ?: IllegalStateException("Unable to initialize the local llama.cpp native library.", e)
                _state.value = InferenceEngine.State.Error(reported)
                Log.e(TAG, "Failed to load native library; error is available in the local engine status.", e)
                // A missing/incompatible .so is a recoverable provider failure, not an app-wide crash.
                // Only preserve coroutine cancellation and truly fatal VM/thread errors.
                if (e is CancellationException || e is VirtualMachineError || e is ThreadDeath) {
                    throw e
                }
            }
        }
    }

    /**
     * Re-attempt backend initialization only after a failed initialization.
     *
     * A successful backend is never initialized twice. When the first attempt
     * failed before llama_backend_init(), re-running the bounded backend scan is
     * safe and lets the provider recover without restarting the app.
     */
    override suspend fun retryInitialization() = withContext(llamaDispatcher) {
        val previous = _state.value
        check(previous is InferenceEngine.State.Error) {
            "Native initialization retry is only valid from Error state."
        }
        check(!_nativeBackendInitialized) {
            "The GGML backend is already initialized; unload the model instead of reinitializing it."
        }

        _state.value = InferenceEngine.State.Initializing
        try {
            if (!_nativeLibraryLoaded) {
                System.loadLibrary("ai-chat")
                _nativeLibraryLoaded = true
            }

            val backendResult = init(nativeLibDir)
            if (backendResult != 0) {
                val nativeDetail = runCatching { lastNativeError().trim() }
                    .getOrDefault("")
                    .takeLast(1800)
                throw IllegalStateException(
                    "GGML backend reinitialization failed (native code $backendResult)." +
                        if (nativeDetail.isNotBlank()) " $nativeDetail"
                        else " No dynamic CPU backend was registered. Check extracted arm64-v8a libraries."
                )
            }

            _nativeBackendInitialized = true
            _state.value = InferenceEngine.State.Initialized
            Log.i(TAG, "GGML backend recovered and initialized.")
        } catch (error: Throwable) {
            val reported = error as? Exception
                ?: IllegalStateException("Unable to reinitialize the local llama.cpp backend.", error)
            _state.value = InferenceEngine.State.Error(reported)
            Log.e(TAG, "Native backend retry failed; details remain available in local engine status.", error)
            if (error is CancellationException || error is VirtualMachineError || error is ThreadDeath) {
                throw error
            }
            throw reported
        }
        Unit
    }

    /**
     * Load the LLM
     */
    override suspend fun loadModel(pathToModel: String, contextTokens: Int) =
        withContext(llamaDispatcher) {
            check(_state.value is InferenceEngine.State.Initialized) {
                "Cannot load model in ${_state.value.javaClass.simpleName}!"
            }
            require(
                contextTokens in InferenceEngine.MIN_MOBILE_CONTEXT_TOKENS..InferenceEngine.DEFAULT_MOBILE_CONTEXT_TOKENS &&
                    contextTokens % 256 == 0
            ) { "Qwen3 mobile context must be 2,048–4,096 tokens in 256-token increments." }

            try {
                Log.i(TAG, "Checking access to model file... \n$pathToModel")
                File(pathToModel).let {
                    require(it.exists()) { "File not found" }
                    require(it.isFile) { "Not a valid file" }
                    require(it.canRead()) { "Cannot read file" }
                }

                Log.i(TAG, "Loading model... \n$pathToModel")
                _readyForSystemPrompt = false
                _state.value = InferenceEngine.State.LoadingModel
                load(pathToModel).let { result ->
                    if (result != 0) {
                        val nativeDetail = runCatching { lastNativeError().trim() }
                            .getOrDefault("")
                            .takeLast(1800)
                        val detail = if (nativeDetail.isNotBlank()) {
                            " Native GGML diagnostic: $nativeDetail"
                        } else {
                            " The native backend returned no detailed GGML log. Check device ABI, CPU backend loading and free RAM."
                        }
                        throw IllegalStateException(
                            "llama.cpp model load failed (native code $result).$detail"
                        )
                    }
                }
                prepare(contextTokens).let { result ->
                    if (result != 0) {
                        val detail = when (result) {
                            1 -> "Unable to allocate the llama.cpp inference context for " + contextTokens + " tokens."
                            2 -> "The GGUF model's chat template could not be initialized."
                            3 -> "The model's token sampler could not be initialized."
                            4 -> "The native model was not loaded before context preparation."
                            5 -> "Native inference resources were not fully released before retry."
                            8 -> "The requested native context size is outside the supported mobile range."
                            else -> "Unknown native model preparation failure."
                        }
                        val nativeDetail = runCatching { lastNativeError().trim() }
                            .getOrDefault("")
                            .takeLast(1200)
                        throw IOException(
                            "$detail (native code $result)." +
                                if (nativeDetail.isNotBlank()) " Native GGML diagnostic: $nativeDetail" else ""
                        )
                    }
                }
                Log.i(TAG, "Model loaded!")
                _readyForSystemPrompt = true

                _cancelGeneration = false
                _state.value = InferenceEngine.State.ModelReady
            } catch (e: Exception) {
                Log.e(TAG, (e.message ?: "Error loading model") + "\n" + pathToModel, e)
                _state.value = InferenceEngine.State.Error(e)
                throw e
            }
        }

    /**
     * Process the plain text system prompt
     *
     * TODO-han.yin: return error code if system prompt not correct processed?
     */
    override suspend fun setSystemPrompt(prompt: String) =
        withContext(llamaDispatcher) {
            require(prompt.isNotBlank()) { "Cannot process empty system prompt!" }
            check(_readyForSystemPrompt) { "System prompt must be set ** RIGHT AFTER ** model loaded!" }
            check(_state.value is InferenceEngine.State.ModelReady) {
                "Cannot process system prompt in ${_state.value.javaClass.simpleName}!"
            }

            Log.i(TAG, "Sending system prompt...")
            _readyForSystemPrompt = false
            _state.value = InferenceEngine.State.ProcessingSystemPrompt
            processSystemPrompt(prompt).let { result ->
                if (result != 0) {
                    RuntimeException("Failed to process system prompt: $result").also {
                        _state.value = InferenceEngine.State.Error(it)
                        throw it
                    }
                }
            }
            Log.i(TAG, "System prompt processed! Awaiting user prompt...")
            _state.value = InferenceEngine.State.ModelReady
        }

    override suspend fun countPromptTokens(message: String): Int = withContext(llamaDispatcher) {
        require(message.isNotEmpty()) { "User prompt discarded due to being empty!" }
        check(_state.value is InferenceEngine.State.ModelReady) {
            "Token estimation requires a loaded model: ${_state.value.javaClass.simpleName}"
        }
        nativeCountPromptTokens(message).also {
            check(it >= 0) { "The native tokenizer could not estimate this prompt." }
        }
    }

    override suspend fun availablePromptTokens(predictLength: Int): Int = withContext(llamaDispatcher) {
        check(_state.value is InferenceEngine.State.ModelReady) {
            "Context estimation requires a loaded model: ${_state.value.javaClass.simpleName}"
        }
        nativeAvailablePromptTokens(predictLength.coerceIn(1, InferenceEngine.DEFAULT_PREDICT_LENGTH)).also {
            check(it >= 0) { "The native engine could not calculate remaining context." }
        }
    }

    /**
     * Send plain text user prompt to LLM, which starts generating tokens in a [Flow]
     */
    override fun sendUserPrompt(
        message: String,
        predictLength: Int,
    ): Flow<String> = flow {
        require(message.isNotEmpty()) { "User prompt discarded due to being empty!" }
        check(_state.value is InferenceEngine.State.ModelReady) {
            "User prompt discarded due to: ${_state.value.javaClass.simpleName}"
        }

        try {
            Log.i(TAG, "Sending user prompt...")
            _readyForSystemPrompt = false
            _state.value = InferenceEngine.State.ProcessingUserPrompt

            processUserPrompt(message, predictLength).let { result ->
                if (result != 0) {
                    val error = IllegalArgumentException(
                        when (result) {
                            3 -> "Prompt exceeds the local model context. Shorten the message or reduce saved context."
                            else -> "The local model could not process this prompt (native code $result)."
                        }
                    )
                    Log.e(TAG, error.message ?: "Failed to process user prompt")
                    _state.value = InferenceEngine.State.ModelReady
                    throw error
                }
            }

            Log.i(TAG, "User prompt processed. Generating assistant prompt...")
            _state.value = InferenceEngine.State.Generating
            while (!_cancelGeneration) {
                generateNextToken()?.let { utf8token ->
                    if (utf8token.isNotEmpty()) emit(utf8token)
                } ?: break
            }
            if (_cancelGeneration) {
                Log.i(TAG, "Assistant generation aborted per requested.")
            } else {
                Log.i(TAG, "Assistant generation complete. Awaiting user prompt...")
            }
            _state.value = InferenceEngine.State.ModelReady
        } catch (e: CancellationException) {
            Log.i(TAG, "Assistant generation's flow collection cancelled.")
            _state.value = InferenceEngine.State.ModelReady
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error during generation!", e)
            _state.value = InferenceEngine.State.Error(e)
            throw e
        }
    }.flowOn(llamaDispatcher)

    /**
     * Benchmark the model
     */
    override suspend fun bench(pp: Int, tg: Int, pl: Int, nr: Int): String =
        withContext(llamaDispatcher) {
            check(_state.value is InferenceEngine.State.ModelReady) {
                "Benchmark request discarded due to: $state"
            }
            Log.i(TAG, "Start benchmark (pp: $pp, tg: $tg, pl: $pl, nr: $nr)")
            _readyForSystemPrompt = false   // Just to be safe
            _state.value = InferenceEngine.State.Benchmarking
            benchModel(pp, tg, pl, nr).also {
                _state.value = InferenceEngine.State.ModelReady
            }
        }

    /**
     * Unloads the model and frees resources, or reset error states
     */
    override fun cleanUp() {
        _cancelGeneration = true
        runBlocking(llamaDispatcher) {
            when (val state = _state.value) {
                is InferenceEngine.State.ModelReady -> {
                    Log.i(TAG, "Unloading model and free resources...")
                    _readyForSystemPrompt = false
                    _state.value = InferenceEngine.State.UnloadingModel

                    unload()

                    _state.value = InferenceEngine.State.Initialized
                    Log.i(TAG, "Model unloaded!")
                    Unit
                }

                is InferenceEngine.State.Error -> {
                    Log.i(TAG, "Resetting error states and releasing any partial native model resources...")
                    if (_nativeLibraryLoaded && _nativeBackendInitialized) {
                        unload()
                    }
                    _readyForSystemPrompt = false
                    _state.value = if (_nativeBackendInitialized) {
                        InferenceEngine.State.Initialized
                    } else {
                        InferenceEngine.State.Error(state.exception)
                    }
                    Log.i(TAG, "Error state cleanup complete.")
                    Unit
                }

                else -> throw IllegalStateException("Cannot unload model in ${state.javaClass.simpleName}")
            }
        }
    }

    /**
     * Cancel all ongoing coroutines and free GGML backends
     */
    override fun destroy() {
        _cancelGeneration = true
        runBlocking(llamaDispatcher) {
            _readyForSystemPrompt = false
            if (_nativeLibraryLoaded) {
                if (_nativeBackendInitialized) {
                    when (_state.value) {
                        is InferenceEngine.State.Uninitialized -> Unit
                        is InferenceEngine.State.Initialized -> Unit
                        else -> unload()
                    }
                    shutdown()
                }
                _nativeBackendInitialized = false
                _nativeLibraryLoaded = false
            }
        }
        llamaScope.cancel()
    }
}
