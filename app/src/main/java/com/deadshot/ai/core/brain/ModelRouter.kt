package com.deadshot.ai.core.brain

/**
 * Privacy-aware routing. Local models can process personal and confidential data.
 * Cloud providers can process public data and only explicitly opted-in personal data.
 */
class ModelRouter(
    providers: List<ModelProvider> = emptyList(),
    private val onlineAvailable: () -> Boolean = { false }
) {
    @Volatile
    private var providers: List<ModelProvider> = providers.toList()

    @Synchronized
    fun replaceProviders(next: List<ModelProvider>) {
        require(next.map { it.id }.distinct().size == next.size) {
            "Model provider IDs must be unique."
        }
        providers = next.toList()
    }

    /**
     * AUTO is network-aware: validated internet selects Gemini first; offline routing prefers
     * the selected local reasoning GGUF (Qwen Master Brain), with FunctionGemma available only
     * as the narrow action-router fallback. Privacy eligibility never widens during fallback.
     */
    fun candidates(request: ModelRequest): List<ModelProvider> {
        val snapshot = providers
        val online = runCatching { onlineAvailable() }.getOrDefault(false)
        val eligible = snapshot.filter { provider ->
            provider.isReady &&
                (request.image == null || provider.supportsImages) &&
                when (request.providerMode) {
                    ProviderMode.LOCAL_ONLY -> provider.isLocal
                    ProviderMode.CLOUD_ONLY -> !provider.isLocal
                    ProviderMode.AUTO -> when {
                        online && request.image == null -> true
                        else -> provider.isLocal
                    }
                } &&
                when (request.sensitivity) {
                    DataSensitivity.PUBLIC -> true
                    DataSensitivity.PERSONAL -> provider.isLocal || provider.supportsPersonalData
                    DataSensitivity.CONFIDENTIAL -> provider.isLocal
                }
        }
        return when (request.providerMode) {
            ProviderMode.AUTO -> if (online && request.image == null) {
                eligible.sortedBy { it.isLocal }
            } else {
                eligible.filter { it.isLocal }
            }
            else -> eligible
        }
    }

    fun route(request: ModelRequest): ModelRouteResult {
        val snapshot = providers
        val eligible = candidates(request).firstOrNull()
        return eligible?.let { ModelRouteResult.Available(it) }
            ?: ModelRouteResult.Unavailable(
                when {
                    request.providerMode == ProviderMode.CLOUD_ONLY &&
                        request.sensitivity == DataSensitivity.CONFIDENTIAL ->
                        "Confidential data cannot be sent to Gemini or any other cloud provider. Choose the local-only FunctionGemma route."
                    request.providerMode == ProviderMode.CLOUD_ONLY &&
                        snapshot.none { !it.isLocal && it.isReady } ->
                        "Gemini Cloud is not configured or ready. Add a Gemini API key in Security."
                    request.providerMode == ProviderMode.CLOUD_ONLY &&
                        request.sensitivity == DataSensitivity.PERSONAL &&
                        snapshot.any { !it.isLocal && it.isReady } ->
                        "Personal-data transfer to Gemini is disabled. Enable the explicit privacy opt-in in Security."
                    request.image != null && request.providerMode != ProviderMode.CLOUD_ONLY &&
                        snapshot.none { it.isReady && it.isLocal && it.supportsImages } ->
                        "FunctionGemma is text-only. No locally loaded image-capable model is available for this request."
                    request.providerMode == ProviderMode.LOCAL_ONLY &&
                        snapshot.none { it.isReady && it.isLocal } ->
                        "Local FunctionGemma is not loaded. Install and load FunctionGemma in Security."
                    request.sensitivity == DataSensitivity.CONFIDENTIAL ->
                        "Confidential requests are device-only. Load FunctionGemma to process this message locally."
                    snapshot.none { it.isReady } ->
                        "No AI route is ready. Download and load FunctionGemma or configure Gemini Cloud."
                    else ->
                        "No configured AI provider is permitted to process this request's data sensitivity."
                }
            )
    }

    fun configuredProviderIds(): List<String> = providers.map { it.id }

    fun hasReadyProvider(): Boolean = providers.any { it.isReady }

    fun hasReadyLocalProvider(): Boolean = providers.any { it.isLocal && it.isReady }

    fun hasReadyGeneralReasoningProvider(): Boolean =
        providers.any { it.isReady && it.supportsGeneralReasoning }

    fun hasReadyOnlineProvider(): Boolean = providers.any { !it.isLocal && it.isReady }
}
