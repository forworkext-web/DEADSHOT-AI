package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.ModelProvider

/**
 * Enforces DEADSHOT's single-local-brain contract at the production runtime boundary.
 *
 * FunctionGemma and other historical model adapters may remain in migration/rollback
 * sources, but they cannot be inserted into the active provider list. Gemini remains
 * an optional cloud provider and is not counted as a local model.
 */
internal object ActiveLocalModelPolicy {
    const val ACTIVE_LOCAL_PROVIDER_ID = "local-qwen3-1.7b"

    fun validate(providers: List<ModelProvider>): List<ModelProvider> {
        require(providers.map { it.id }.distinct().size == providers.size) {
            "Active AI provider IDs must be unique."
        }

        val localProviders = providers.filter { it.isLocal }
        require(localProviders.size <= 1) {
            "Only one local LLM may be active. DEADSHOT uses Qwen3-1.7B as its sole local brain."
        }
        require(localProviders.all { it.id == ACTIVE_LOCAL_PROVIDER_ID }) {
            "Qwen3-1.7B is the only permitted active local LLM. FunctionGemma is not an active brain."
        }

        return providers.toList()
    }
}
