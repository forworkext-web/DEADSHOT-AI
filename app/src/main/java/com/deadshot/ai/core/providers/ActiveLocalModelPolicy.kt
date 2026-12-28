package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.ModelProvider

/**
 * Enforces the production single-local-Master-Brain contract at every provider rebuild.
 * Gemini may be present as an optional cloud provider; no other local model is permitted.
 */
internal object ActiveLocalModelPolicy {
    const val ACTIVE_LOCAL_PROVIDER_ID = "local-qwen3-1.7b"

    fun validate(providers: List<ModelProvider>): List<ModelProvider> {
        require(providers.map { it.id }.distinct().size == providers.size) {
            "Active AI provider IDs must be unique."
        }

        val localProviders = providers.filter { it.isLocal }
        require(localProviders.size == 1 && localProviders.single().id == ACTIVE_LOCAL_PROVIDER_ID) {
            "Qwen3-1.7B must be the only active local Master Brain. Other local models are not permitted."
        }
        return providers.toList()
    }
}
