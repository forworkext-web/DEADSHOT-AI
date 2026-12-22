package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import kotlinx.coroutines.CancellationException

/**
 * Offline FunctionGemma action router.
 *
 * FunctionGemma is intentionally exposed as a narrow function-calling provider, not a
 * replacement for a general knowledge/chat model. Its output is still passed through
 * SkillInvocationParser's strict local allowlist before any skill can execute.
 */
class FunctionGemmaLocalProvider(
    private val runtime: LocalLlamaRuntime
) : ModelProvider {
    override val id: String = "local-functiongemma-270m"
    override val isLocal: Boolean = true
    override val supportsPersonalData: Boolean = true
    override val supportsImages: Boolean = false
    override val isReady: Boolean
        get() = runtime.isFunctionGemmaLoaded

    override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
        return try {
            require(request.image == null) {
                "FunctionGemma is text-only. Image questions need an explicitly selected image-capable provider."
            }
            val userRequest = request.prompt
                .substringAfter("CURRENT USER REQUEST:", request.prompt)
                .trim()
                .take(MAX_USER_REQUEST_CHARS)
            require(userRequest.isNotBlank()) { "The offline action request is empty." }
            require(isSupportedCatalogueIntent(userRequest)) {
                "FunctionGemma is an offline function-calling model, not a general Q&A assistant. This build supports local capability-catalogue lookup and the app's explicit Android navigation commands. General offline conversation is not enabled in this setup. Qwen is retained only as a manually loadable recovery model and is not part of automatic routing; reconnect to Gemini for general questions."
            }
            val output = runtime.generateFunctionGemma(userRequest)
            require(output.contains("<start_function_call>") && output.contains("<end_function_call>")) {
                "FunctionGemma did not produce a valid registered function call. No local action was executed."
            }
            Result.success(ModelResponse(output, id))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    private companion object {
        const val MAX_USER_REQUEST_CHARS = 2_000

        fun isSupportedCatalogueIntent(text: String): Boolean {
            val normalized = text.lowercase()
            val english = listOf(
                "skill", "skills", "capability", "capabilities", "installed feature",
                "available feature", "what can deadshot do", "local module", "setup skill",
                "list feature", "list module"
            )
            val bengali = listOf(
                "স্কিল", "স্কিলস", "দক্ষতা", "ক্যাপাবিলিটি", "ফিচার", "সুবিধা",
                "কি কি পারে", "কী কী পারে", "ইনস্টল করা", "সেটআপ", "মডিউল"
            )
            return english.any(normalized::contains) || bengali.any(normalized::contains)
        }
    }
}
