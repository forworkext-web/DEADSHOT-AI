#include <android/log.h>
#include <jni.h>
#include <iomanip>
#include <cmath>
#include <algorithm>
#include <vector>
#include <exception>
#include <string>
#include <unistd.h>
#include <mutex>
#include <sampling.h>

#include "logging.h"
#include "chat.h"
#include "common.h"
#include "llama.h"

template<class T>
static std::string join(const std::vector<T> &values, const std::string &delim) {
    std::ostringstream str;
    for (size_t i = 0; i < values.size(); i++) {
        str << values[i];
        if (i < values.size() - 1) { str << delim; }
    }
    return str.str();
}

/**
 * LLama resources: context, model, batch and sampler
 */
constexpr int   N_THREADS_MIN           = 2;
constexpr int   N_THREADS_MAX           = 4;
constexpr int   N_THREADS_HEADROOM      = 2;

// Qwen3-1.7B mobile profile: 4K context is a bounded starting point; device testing may tune it.
constexpr int   MAX_CONTEXT_SIZE        = 4096;
static int      g_active_context_size  = MAX_CONTEXT_SIZE;
constexpr int   OVERFLOW_HEADROOM       = 4;
constexpr int   BATCH_SIZE              = 32;
constexpr float DEFAULT_SAMPLER_TEMP    = 0.3f;

static llama_model                      * g_model;
static llama_context                    * g_context;
static common_batch                       g_batch;
static common_chat_templates_ptr          g_chat_templates;
static common_sampler                   * g_sampler;

// Keep the most recent GGML warning/error so the Android UI can show the real
// loader failure instead of only the generic JNI return code.
static std::mutex g_native_diagnostic_mutex;
static std::string g_native_diagnostic;

static void append_native_diagnostic(const std::string & message) {
    std::lock_guard<std::mutex> lock(g_native_diagnostic_mutex);
    if (!g_native_diagnostic.empty()) g_native_diagnostic += "\\n";
    g_native_diagnostic += message;
    if (g_native_diagnostic.size() > 4096) {
        g_native_diagnostic.erase(0, g_native_diagnostic.size() - 4096);
    }
}

static void deadshot_llama_log_callback(enum ggml_log_level level, const char * text, void * user) {
    if ((level == GGML_LOG_LEVEL_WARN || level == GGML_LOG_LEVEL_ERROR) && text != nullptr) {
        append_native_diagnostic(text);
    }
    aichat_android_log_callback(level, text, user);
}

/** Release resources created by prepare(), preserving the loaded model for a retry. */
static void clear_partial_prepare_resources() {
    g_active_context_size = MAX_CONTEXT_SIZE;
    if (g_sampler) {
        common_sampler_free(g_sampler);
        g_sampler = nullptr;
    }
    g_chat_templates.reset();
    g_batch = common_batch();
    if (g_context) {
        llama_free(g_context);
        g_context = nullptr;
    }
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_arm_aichat_internal_InferenceEngineImpl_init(JNIEnv *env, jobject /*unused*/, jstring nativeLibDir) {
    llama_log_set(deadshot_llama_log_callback, nullptr);
    {
        std::lock_guard<std::mutex> lock(g_native_diagnostic_mutex);
        g_native_diagnostic.clear();
    }

    if (nativeLibDir == nullptr) {
        append_native_diagnostic("GGML backend initialization failed: Android nativeLibraryDir was null.");
        return 1;
    }

    const auto *path_to_backend = env->GetStringUTFChars(nativeLibDir, nullptr);
    if (path_to_backend == nullptr) {
        append_native_diagnostic("GGML backend initialization failed: could not read Android nativeLibraryDir.");
        return 1;
    }

    // Copy the JNI string before releasing it. Native initialization can be
    // retried after a transient failure, so never leave a JNI string pinned.
    const std::string backend_path(path_to_backend);
    env->ReleaseStringUTFChars(nativeLibDir, path_to_backend);

    try {
        // A failed first attempt may already have registered some plugins. Do
        // not scan the same directory twice and register duplicate backends.
        size_t backend_count = ggml_backend_reg_count();
        if (backend_count == 0) {
            LOGi("Loading GGML backend plugins from extracted native library directory: %s", backend_path.c_str());
            ggml_backend_load_all_from_path(backend_path.c_str());
            backend_count = ggml_backend_reg_count();
        }

        // Some llama.cpp builds expose a fallback loader that searches their
        // standard plugin locations. Try it only if the explicit scan found none.
        if (backend_count == 0) {
            LOGw("No GGML backends loaded from nativeLibraryDir; trying the default backend search path.");
            ggml_backend_load_all();
            backend_count = ggml_backend_reg_count();
        }

        if (backend_count == 0) {
            append_native_diagnostic(
                "No GGML backends were registered. Ensure arm64-v8a libggml-cpu-*.so plugins "
                "are extracted into ApplicationInfo.nativeLibraryDir (packaging.jniLibs.useLegacyPackaging=true)."
            );
            return 2;
        }

        std::string registered;
        for (size_t i = 0; i < backend_count; ++i) {
            if (!registered.empty()) registered += ", ";
            registered += ggml_backend_reg_name(ggml_backend_reg_get(i));
        }
        LOGi("Registered %zu GGML backend(s): %s", backend_count, registered.c_str());

        llama_backend_init();
        LOGi("GGML backends initialized; llama.cpp is ready.");
        return 0;
    } catch (const std::exception &error) {
        append_native_diagnostic(std::string("C++ exception during GGML backend initialization: ") + error.what());
        llama_backend_free();
        return 3;
    } catch (...) {
        append_native_diagnostic("Unknown C++ exception during GGML backend initialization.");
        return 3;
    }
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_arm_aichat_internal_InferenceEngineImpl_load(JNIEnv *env, jobject, jstring jmodel_path) {
    llama_model_params model_params = llama_model_default_params();
    // Let llama.cpp select mmap only when the active Android backend supports it.
    // Forcing MMAP can make an otherwise loadable model fail on devices/backends
    // with restricted mapping support; AUTO keeps the file-backed fast path where safe.
    model_params.load_mode = LLAMA_LOAD_MODE_AUTO;
    model_params.lazy_mode = LLAMA_LAZY_MODE_AUTO;

    {
        std::lock_guard<std::mutex> lock(g_native_diagnostic_mutex);
        g_native_diagnostic.clear();
    }
    if (jmodel_path == nullptr) {
        append_native_diagnostic("Qwen3 model load rejected: model path was null.");
        return 4;
    }
    if (g_model != nullptr) {
        append_native_diagnostic("Qwen3 model load rejected: a model is already resident; unload before loading another model.");
        return 5;
    }

    const auto *model_path_chars = env->GetStringUTFChars(jmodel_path, nullptr);
    if (model_path_chars == nullptr) {
        append_native_diagnostic("Qwen3 model load rejected: JNI could not read the model path.");
        return 6;
    }
    const std::string model_path(model_path_chars);
    env->ReleaseStringUTFChars(jmodel_path, model_path_chars);
    LOGd("%s: Loading model from: \n%s\n", __func__, model_path.c_str());

    try {
        auto *model = llama_model_load_from_file(model_path.c_str(), model_params);
        if (!model) {
            append_native_diagnostic("llama_model_load_from_file returned null. Check available memory, GGUF compatibility, arm64 CPU backend loading and model file integrity.");
            LOGe("%s: llama_model_load_from_file returned null; inspect lastNativeError().", __func__);
            return 1;
        }
        g_model = model;
        return 0;
    } catch (const std::exception &error) {
        append_native_diagnostic(std::string("C++ exception while loading Qwen3: ") + error.what());
        return 2;
    } catch (...) {
        append_native_diagnostic("Unknown C++ exception while loading Qwen3.");
        return 3;
    }
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_arm_aichat_internal_InferenceEngineImpl_lastNativeError(JNIEnv *env, jobject /*unused*/) {
    std::string snapshot;
    {
        std::lock_guard<std::mutex> lock(g_native_diagnostic_mutex);
        snapshot = g_native_diagnostic;
    }
    return env->NewStringUTF(snapshot.c_str());
}

static llama_context *init_context(llama_model *model, const int n_ctx = MAX_CONTEXT_SIZE) {
    if (!model) {
        LOGe("%s: model cannot be null", __func__);
        return nullptr;
    }

    // Multi-threading setup
    const int n_threads = std::max(N_THREADS_MIN, std::min(N_THREADS_MAX,
                                                     (int) sysconf(_SC_NPROCESSORS_ONLN) -
                                                     N_THREADS_HEADROOM));
    LOGi("%s: Using %d threads", __func__, n_threads);

    // Context parameters setup
    llama_context_params ctx_params = llama_context_default_params();
    const int trained_context_size = llama_model_n_ctx_train(model);
    if (n_ctx > trained_context_size) {
        LOGw("%s: Model was trained with only %d context size! Enforcing %d context size...",
             __func__, trained_context_size, n_ctx);
    }
    ctx_params.n_ctx = n_ctx;
    ctx_params.n_batch = BATCH_SIZE;
    ctx_params.n_ubatch = BATCH_SIZE;
    ctx_params.n_threads = n_threads;
    ctx_params.n_threads_batch = n_threads;
    auto *context = llama_init_from_model(g_model, ctx_params);
    if (context == nullptr) {
        LOGe("%s: llama_init_from_model() returned null)", __func__);
    }
    return context;
}

static common_sampler *new_sampler(float temp) {
    common_params_sampling sparams;
    sparams.temp = temp;
    return common_sampler_init(g_model, sparams);
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_arm_aichat_internal_InferenceEngineImpl_prepare(JNIEnv * /*env*/, jobject /*unused*/, jint contextTokens) {
    try {
        if (contextTokens < 2048 || contextTokens > MAX_CONTEXT_SIZE || contextTokens % 256 != 0) {
            append_native_diagnostic("Requested Qwen3 mobile context must be 2,048-4,096 tokens in 256-token increments.");
            return 8;
        }
        if (g_model == nullptr) {
            append_native_diagnostic("Model preparation rejected because no GGUF model is resident.");
            return 4;
        }
        if (g_context != nullptr || g_sampler != nullptr || g_chat_templates) {
            append_native_diagnostic("Model preparation rejected because partial inference resources are still resident.");
            return 5;
        }

        auto *context = init_context(g_model, contextTokens);
        if (!context) {
            append_native_diagnostic("llama_init_from_model could not allocate the inference context; available RAM may be insufficient.");
            return 1;
        }

        g_context = context;
        g_batch = common_batch(context);
        g_chat_templates = common_chat_templates_init(g_model, "");
        if (!g_chat_templates) {
            append_native_diagnostic("The loaded GGUF model did not provide a usable chat template.");
            LOGe("%s: chat template initialization failed", __func__);
            clear_partial_prepare_resources();
            return 2;
        }

        g_sampler = new_sampler(DEFAULT_SAMPLER_TEMP);
        if (!g_sampler) {
            append_native_diagnostic("llama.cpp could not initialize the token sampler.");
            LOGe("%s: sampler initialization failed", __func__);
            clear_partial_prepare_resources();
            return 3;
        }
        g_active_context_size = contextTokens;
        append_native_diagnostic("Qwen3 inference context prepared with " + std::to_string(contextTokens) + " tokens.");
        return 0;
    } catch (const std::exception &error) {
        append_native_diagnostic(std::string("C++ exception while preparing Qwen3 inference context: ") + error.what());
        clear_partial_prepare_resources();
        return 6;
    } catch (...) {
        append_native_diagnostic("Unknown C++ exception while preparing Qwen3 inference context.");
        clear_partial_prepare_resources();
        return 7;
    }
}

static std::string get_backend() {
    std::vector<std::string> backends;
    for (size_t i = 0; i < ggml_backend_reg_count(); i++) {
        auto *reg = ggml_backend_reg_get(i);
        std::string name = ggml_backend_reg_name(reg);
        if (name != "CPU") {
            backends.push_back(ggml_backend_reg_name(reg));
        }
    }
    return backends.empty() ? "CPU" : join(backends, ",");
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_arm_aichat_internal_InferenceEngineImpl_systemInfo(JNIEnv *env, jobject /*unused*/) {
    return env->NewStringUTF(llama_print_system_info());
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_arm_aichat_internal_InferenceEngineImpl_benchModel(JNIEnv *env, jobject /*unused*/, jint pp, jint tg,
                                                      jint pl, jint nr) {
    auto *context = init_context(g_model, pp);
    if (!context) {
        const auto *const err_msg = "Fail to init_context! Bench aborted.";
        LOGe(err_msg);
        return env->NewStringUTF(err_msg);
    }

    auto pp_avg = 0.0;
    auto tg_avg = 0.0;
    auto pp_std = 0.0;
    auto tg_std = 0.0;

    const uint32_t n_ctx = llama_n_ctx(context);
    LOGi("n_ctx = %d", n_ctx);

    int i, j;
    int nri;
    for (nri = 0; nri < nr; nri++) {
        LOGi("Benchmark prompt processing (pp = %d)", pp);

        common_batch batch(context);

        const int n_tokens = pp;
        for (i = 0; i < n_tokens; i++) {
            batch.add(0, i, 0, false);
        }

        batch.set_output(batch.size() - 1, true);
        llama_memory_clear(llama_get_memory(context), false);

        const auto t_pp_start = ggml_time_us();
        if (llama_process(context, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) {
            LOGe("llama_decode() failed during prompt processing");
        }
        const auto t_pp_end = ggml_time_us();

        // bench text generation

        LOGi("Benchmark text generation (tg = %d)", tg);

        llama_memory_clear(llama_get_memory(context), false);
        const auto t_tg_start = ggml_time_us();
        for (i = 0; i < tg; i++) {
            batch.clear();
            for (j = 0; j < pl; j++) {
                batch.add(0, i, j, true);
            }

            if (llama_process(context, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) {
                LOGe("llama_decode() failed during text generation");
            }
        }
        const auto t_tg_end = ggml_time_us();

        llama_memory_clear(llama_get_memory(context), false);

        const auto t_pp = double(t_pp_end - t_pp_start) / 1000000.0;
        const auto t_tg = double(t_tg_end - t_tg_start) / 1000000.0;

        const auto speed_pp = double(pp) / t_pp;
        const auto speed_tg = double(pl * tg) / t_tg;

        pp_avg += speed_pp;
        tg_avg += speed_tg;

        pp_std += speed_pp * speed_pp;
        tg_std += speed_tg * speed_tg;

        LOGi("pp %f t/s, tg %f t/s", speed_pp, speed_tg);
    }

    llama_free(context);

    pp_avg /= double(nr);
    tg_avg /= double(nr);

    if (nr > 1) {
        pp_std = sqrt(pp_std / double(nr - 1) - pp_avg * pp_avg * double(nr) / double(nr - 1));
        tg_std = sqrt(tg_std / double(nr - 1) - tg_avg * tg_avg * double(nr) / double(nr - 1));
    } else {
        pp_std = 0;
        tg_std = 0;
    }

    char model_desc[128];
    llama_model_desc(g_model, model_desc, sizeof(model_desc));

    const auto model_size = double(llama_model_size(g_model)) / 1024.0 / 1024.0 / 1024.0;
    const auto model_n_params = double(llama_model_n_params(g_model)) / 1e9;

    const auto backend = get_backend();
    std::stringstream result;
    result << std::setprecision(3);
    result << "| model | size | params | backend | test | t/s |\n";
    result << "| --- | --- | --- | --- | --- | --- |\n";
    result << "| " << model_desc << " | " << model_size << "GiB | " << model_n_params << "B | "
           << backend << " | pp " << pp << " | " << pp_avg << " ± " << pp_std << " |\n";
    result << "| " << model_desc << " | " << model_size << "GiB | " << model_n_params << "B | "
           << backend << " | tg " << tg << " | " << tg_avg << " ± " << tg_std << " |\n";
    return env->NewStringUTF(result.str().c_str());
}


/**
 * Completion loop's long-term states:
 * - chat management
 * - position tracking
 */
constexpr const char *ROLE_SYSTEM       = "developer";
constexpr const char *ROLE_USER         = "user";
constexpr const char *ROLE_ASSISTANT    = "assistant";

static std::vector<common_chat_msg> chat_msgs;
static llama_pos system_prompt_position;
static llama_pos current_position;

static void reset_long_term_states(const bool clear_kv_cache = true) {
    chat_msgs.clear();
    system_prompt_position = 0;
    current_position = 0;

    if (clear_kv_cache && g_context) {
        llama_memory_clear(llama_get_memory(g_context), false);
    }
}

/**
 * TODO-hyin: implement sliding-window version as a better alternative
 *
 * Context shifting by discarding the older half of the tokens appended after system prompt:
 * - take the [system_prompt_position] first tokens from the original prompt
 * - take half of the last (system_prompt_position - system_prompt_position) tokens
 * - recompute the logits in batches
 */
static void shift_context() {
    const int n_discard = (current_position - system_prompt_position) / 2;
    LOGi("%s: Discarding %d tokens", __func__, n_discard);
    llama_memory_seq_rm(llama_get_memory(g_context), 0, system_prompt_position, system_prompt_position + n_discard);
    llama_memory_seq_add(llama_get_memory(g_context), 0, system_prompt_position + n_discard, current_position, -n_discard);
    current_position -= n_discard;
    LOGi("%s: Context shifting done! Current position: %d", __func__, current_position);
}

static std::string chat_add_and_format(const std::string &role, const std::string &content) {
    common_chat_msg new_msg;
    new_msg.role = role;
    new_msg.content = content;
    // Respect the model's embedded Jinja chat template (required by newer instruction models).
    // Fall back to the legacy formatter if a third-party template cannot be evaluated.
    std::string formatted;
    try {
        formatted = common_chat_format_single(
                g_chat_templates.get(), chat_msgs, new_msg, role == ROLE_USER, /* use_jinja */ true);
    } catch (const std::exception & error) {
        LOGw("%s: Jinja chat formatting failed (%s); using legacy formatter.", __func__, error.what());
        formatted = common_chat_format_single(
                g_chat_templates.get(), chat_msgs, new_msg, role == ROLE_USER, /* use_jinja */ false);
    }
    chat_msgs.push_back(new_msg);
    LOGi("%s: Added %s message (%zu chars)", __func__, role.c_str(), content.size());
    return formatted;
}

/**
 * Completion loop's short-term states:
 * - stop generation position
 * - token chars caching
 * - current assistant message being generated
 */
static llama_pos stop_generation_position;
static std::string cached_token_chars;
static std::ostringstream assistant_ss;

static void reset_short_term_states() {
    stop_generation_position = 0;
    cached_token_chars.clear();
    assistant_ss.str("");
}

static int decode_tokens_in_batches(
        llama_context *context,
        common_batch &batch,
        const llama_tokens &tokens,
        const llama_pos start_pos,
        const bool compute_last_logit = false) {
    // Process tokens in batches using the global batch
    LOGd("%s: Decode %d tokens starting at position %d", __func__, (int) tokens.size(), start_pos);
    for (int i = 0; i < (int) tokens.size(); i += BATCH_SIZE) {
        const int cur_batch_size = std::min((int) tokens.size() - i, BATCH_SIZE);
        batch.clear();
        LOGv("%s: Preparing a batch size of %d starting at: %d", __func__, cur_batch_size, i);

        // Shift context if current batch cannot fit into the context
        if (start_pos + i + cur_batch_size >= g_active_context_size - OVERFLOW_HEADROOM) {
            LOGw("%s: Current batch won't fit into context! Shifting...", __func__);
            shift_context();
        }

        // Add tokens to the batch with proper positions
        for (int j = 0; j < cur_batch_size; j++) {
            const llama_token token_id = tokens[i + j];
            const llama_pos position = start_pos + i + j;
            const bool want_logit = compute_last_logit && (i + j == tokens.size() - 1);
            batch.add(token_id, position, 0, want_logit);
        }

        // Decode this batch
        const int decode_result = llama_process(context, LLAMA_PROCESS_TYPE_DECODE, batch.get());
        if (decode_result) {
            LOGe("%s: llama_decode failed w/ %d", __func__, decode_result);
            return 1;
        }
    }
    return 0;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_arm_aichat_internal_InferenceEngineImpl_processSystemPrompt(
        JNIEnv *env,
        jobject /*unused*/,
        jstring jsystem_prompt
) {
    // Reset long-term & short-term states
    reset_long_term_states();
    reset_short_term_states();

    // Obtain system prompt from JEnv
    const auto *system_prompt = env->GetStringUTFChars(jsystem_prompt, nullptr);
    LOGd("%s: System prompt received (%zu chars)", __func__, strlen(system_prompt));
    std::string formatted_system_prompt(system_prompt);

    // Format system prompt if applicable
    const bool has_chat_template = common_chat_templates_was_explicit(g_chat_templates.get());
    if (has_chat_template) {
        formatted_system_prompt = chat_add_and_format(ROLE_SYSTEM, system_prompt);
    }
    env->ReleaseStringUTFChars(jsystem_prompt, system_prompt);

    // Tokenize system prompt
    const auto system_tokens = common_tokenize(g_context, formatted_system_prompt,
                                               has_chat_template, has_chat_template);
    for (auto id: system_tokens) {
        LOGv("token: `%s`\t -> `%d`", common_token_to_piece(g_context, id).c_str(), id);
    }

    // Handle context overflow
    const int max_batch_size = g_active_context_size - OVERFLOW_HEADROOM;
    if ((int) system_tokens.size() > max_batch_size) {
        LOGe("%s: System prompt too long for context! %d tokens, max: %d",
             __func__, (int) system_tokens.size(), max_batch_size);
        return 1;
    }

    // Decode system tokens in batches
    if (decode_tokens_in_batches(g_context, g_batch, system_tokens, current_position)) {
        LOGe("%s: llama_decode() failed!", __func__);
        return 2;
    }

    // Update position
    system_prompt_position = current_position = (int) system_tokens.size();
    return 0;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_arm_aichat_internal_InferenceEngineImpl_nativeAvailablePromptTokens(
        JNIEnv * /*env*/, jobject /*unused*/, jint n_predict
) {
    if (g_context == nullptr || g_model == nullptr) return -1;
    const int remaining = g_active_context_size - OVERFLOW_HEADROOM -
                          (int) current_position - (int) n_predict;
    return std::max(0, remaining);
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_arm_aichat_internal_InferenceEngineImpl_nativeCountPromptTokens(
        JNIEnv *env, jobject /*unused*/, jstring juser_prompt
) {
    if (g_context == nullptr || g_chat_templates == nullptr || juser_prompt == nullptr) return -1;
    const auto *const user_prompt = env->GetStringUTFChars(juser_prompt, nullptr);
    if (user_prompt == nullptr) return -1;
    std::string formatted_user_prompt(user_prompt);
    env->ReleaseStringUTFChars(juser_prompt, user_prompt);

    const bool has_chat_template = common_chat_templates_was_explicit(g_chat_templates.get());
    if (has_chat_template) {
        common_chat_msg new_msg;
        new_msg.role = ROLE_USER;
        new_msg.content = formatted_user_prompt;
        const auto history_copy = chat_msgs;
        try {
            formatted_user_prompt = common_chat_format_single(
                    g_chat_templates.get(), history_copy, new_msg, true, /* use_jinja */ true);
        } catch (const std::exception & error) {
            LOGw("%s: Token-count Jinja formatting failed (%s); using legacy formatter.",
                 __func__, error.what());
            try {
                formatted_user_prompt = common_chat_format_single(
                        g_chat_templates.get(), history_copy, new_msg, true, /* use_jinja */ false);
            } catch (...) {
                return -1;
            }
        }
    }
    const auto tokens = common_tokenize(
            g_context, formatted_user_prompt, has_chat_template, has_chat_template);
    return (jint) tokens.size();
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_arm_aichat_internal_InferenceEngineImpl_processUserPrompt(
        JNIEnv *env,
        jobject /*unused*/,
        jstring juser_prompt,
        jint n_predict
) {
    // Reset short-term states
    reset_short_term_states();

    // Obtain and tokenize user prompt
    const auto *const user_prompt = env->GetStringUTFChars(juser_prompt, nullptr);
    LOGd("%s: User prompt received (%zu chars)", __func__, strlen(user_prompt));
    std::string formatted_user_prompt(user_prompt);

    // Format user prompt if applicable
    const bool has_chat_template = common_chat_templates_was_explicit(g_chat_templates.get());
    if (has_chat_template) {
        formatted_user_prompt = chat_add_and_format(ROLE_USER, user_prompt);
    }
    env->ReleaseStringUTFChars(juser_prompt, user_prompt);

    // Decode formatted user prompts
    auto user_tokens = common_tokenize(g_context, formatted_user_prompt, has_chat_template, has_chat_template);
    // Reserve room for the system prompt, this user message, and the requested
    // response. Reject oversized input rather than silently truncating private context.
    const int user_prompt_size = (int) user_tokens.size();
    const int remaining_context = g_active_context_size - OVERFLOW_HEADROOM - current_position - n_predict;
    if (remaining_context <= 0 || user_prompt_size > remaining_context) {
        LOGe("%s: Prompt exceeds available context (input=%d, remaining=%d, output=%d)",
             __func__, user_prompt_size, remaining_context, n_predict);
        return 3;
    }

    // Decode user tokens in batches
    if (decode_tokens_in_batches(g_context, g_batch, user_tokens, current_position, true)) {
        LOGe("%s: llama_decode() failed!", __func__);
        return 2;
    }

    // Update position using exactly the tokens decoded above.
    current_position += (int) user_tokens.size();
    stop_generation_position = current_position + n_predict;
    return 0;
}

static bool is_valid_utf8(const char *string) {
    if (!string) { return true; }

    const auto *bytes = (const unsigned char *) string;
    int num;

    while (*bytes != 0x00) {
        if ((*bytes & 0x80) == 0x00) {
            // U+0000 to U+007F
            num = 1;
        } else if ((*bytes & 0xE0) == 0xC0) {
            // U+0080 to U+07FF
            num = 2;
        } else if ((*bytes & 0xF0) == 0xE0) {
            // U+0800 to U+FFFF
            num = 3;
        } else if ((*bytes & 0xF8) == 0xF0) {
            // U+10000 to U+10FFFF
            num = 4;
        } else {
            return false;
        }

        bytes += 1;
        for (int i = 1; i < num; ++i) {
            if ((*bytes & 0xC0) != 0x80) {
                return false;
            }
            bytes += 1;
        }
    }
    return true;
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_arm_aichat_internal_InferenceEngineImpl_generateNextToken(
        JNIEnv *env,
        jobject /*unused*/
) {
    // Infinite text generation via context shifting
    if (current_position >= g_active_context_size - OVERFLOW_HEADROOM) {
        LOGw("%s: Context full! Shifting...", __func__);
        shift_context();
    }

    // Stop if reaching the marked position
    if (current_position >= stop_generation_position) {
        LOGw("%s: STOP: hitting stop position: %d", __func__, stop_generation_position);
        return nullptr;
    }

    // Sample next token
    const auto new_token_id = common_sampler_sample(g_sampler, g_context, -1);
    common_sampler_accept(g_sampler, new_token_id, true);

    // Populate the batch with new token, then decode
    g_batch.clear();
    g_batch.add(new_token_id, current_position, 0, true);
    if (llama_process(g_context, LLAMA_PROCESS_TYPE_DECODE, g_batch.get()) != 0) {
        LOGe("%s: llama_decode() failed for generated token", __func__);
        return nullptr;
    }

    // Update position
    current_position++;

    // Stop if next token is EOG
    if (llama_vocab_is_eog(llama_model_get_vocab(g_model), new_token_id)) {
        LOGd("id: %d,\tIS EOG!\nSTOP.", new_token_id);
        chat_add_and_format(ROLE_ASSISTANT, assistant_ss.str());
        return nullptr;
    }

    // If not EOG, convert to text
    auto new_token_chars = common_token_to_piece(g_context, new_token_id);
    cached_token_chars += new_token_chars;

    // Create and return a valid UTF-8 Java string
    jstring result = nullptr;
    if (is_valid_utf8(cached_token_chars.c_str())) {
        result = env->NewStringUTF(cached_token_chars.c_str());
        LOGv("id: %d,\tcached: `%s`,\tnew: `%s`", new_token_id, cached_token_chars.c_str(), new_token_chars.c_str());

        assistant_ss << cached_token_chars;
        cached_token_chars.clear();
    } else {
        LOGv("id: %d,\tappend to cache", new_token_id);
        result = env->NewStringUTF("");
    }
    return result;
}


extern "C"
JNIEXPORT void JNICALL
Java_com_arm_aichat_internal_InferenceEngineImpl_unload(JNIEnv * /*unused*/, jobject /*unused*/) {
    // Reset long-term & short-term states before releasing any backing context.
    reset_long_term_states(g_context != nullptr);
    reset_short_term_states();

    // Error recovery can call unload after a partial model/context preparation.
    // Release only resources that were successfully created and clear every global
    // pointer so a subsequent load cannot reuse freed native memory.
    clear_partial_prepare_resources();
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
}

extern "C"
JNIEXPORT void JNICALL
Java_com_arm_aichat_internal_InferenceEngineImpl_shutdown(JNIEnv *, jobject /*unused*/) {
    llama_backend_free();
}
