package com.deadshot.ai.core.brain

/**
 * Qwen 3 1.7B is the single local Master Brain.
 * AUTO always tries Qwen first; an eligible Gemini provider is a fallback only.
 * Cached latency may order providers within the same locality, never promote cloud
 * ahead of the local Master Brain.
 */
class ModelRouter(
    providers: List<ModelProvider> = emptyList(),
    private val networkAvailable: () -> Boolean = { true },
    private val latencyMillis: (providerId: String) -> Long? = { null }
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

    /** Returns only providers permitted by the explicit mode and data-sensitivity policy. */
    fun candidates(request: ModelRequest): List<ModelProvider> {
        val snapshot = providers
        val eligible = snapshot.filter { provider ->
            provider.isReady &&
                (provider.isLocal || runCatching { networkAvailable() }.getOrDefault(false)) &&
                (request.image == null || provider.supportsImages) &&
                when (request.providerMode) {
                    ProviderMode.LOCAL_ONLY -> provider.isLocal
                    ProviderMode.CLOUD_ONLY -> !provider.isLocal
                    // AUTO is adaptive: either brain may handle ordinary conversation.
                    ProviderMode.AUTO -> true
                } &&
                when (request.sensitivity) {
                    DataSensitivity.PUBLIC -> true
                    DataSensitivity.PERSONAL -> provider.isLocal || provider.supportsPersonalData
                    DataSensitivity.CONFIDENTIAL -> provider.isLocal
                }
        }
        if (eligible.size < 2) return eligible

        // Qwen is always the primary conversational brain. Real cached latency is
        // used only to order providers within the local/cloud groups; it can never
        // move Gemini ahead of Qwen. This prevents a fast cloud probe from silently
        // replacing the selected Master Brain for ordinary chat.
        return eligible.sortedWith(
            compareBy<ModelProvider> { if (it.isLocal) 0 else 1 }
                .thenBy { provider ->
                    runCatching { latencyMillis(provider.id) }
                        .getOrNull()
                        ?.takeIf { it > 0L }
                        ?: Long.MAX_VALUE
                }
        )
    }

    fun route(request: ModelRequest): ModelRouteResult {
        val snapshot = providers
        val eligible = candidates(request).firstOrNull()
        return eligible?.let { ModelRouteResult.Available(it) }
            ?: ModelRouteResult.Unavailable(
                when {
                    request.providerMode == ProviderMode.CLOUD_ONLY &&
                        request.sensitivity == DataSensitivity.CONFIDENTIAL ->
                        "Confidential data cannot be sent to Gemini or any other cloud provider. Choose the local-only Qwen3 route."
                    request.providerMode == ProviderMode.CLOUD_ONLY &&
                        snapshot.none { !it.isLocal && it.isReady } ->
                        "optional cloud provider is not configured or ready. Add an optional Gemini API key in Security."
                    request.providerMode == ProviderMode.CLOUD_ONLY &&
                        request.sensitivity == DataSensitivity.PERSONAL &&
                        snapshot.any { !it.isLocal && it.isReady } ->
                        "The connected online provider is not enabled for personal conversation context."
                    request.image != null && request.providerMode != ProviderMode.CLOUD_ONLY &&
                        snapshot.none { it.isReady && it.isLocal && it.supportsImages } ->
                        "Qwen3-1.7B is text-only and cannot process images. Use an explicitly supported image-capable provider."
                    request.providerMode == ProviderMode.LOCAL_ONLY &&
                        snapshot.none { it.isReady && it.isLocal } ->
                        "Local Qwen3 is not loaded. Install and load Qwen3-1.7B in Security."
                    request.sensitivity == DataSensitivity.CONFIDENTIAL ->
                        "Confidential requests are device-only. Load Qwen3-1.7B to process this message locally."
                    request.providerMode == ProviderMode.AUTO && snapshot.any { !it.isLocal && it.isReady } ->
                        "No eligible provider is ready for this request. Check the Gemini connection or install/load local Qwen3-1.7B."
                    snapshot.none { it.isReady } ->
                        "No AI model is ready. Download and load Qwen3-1.7B or configure optional Gemini cloud support."
                    else ->
                        "No configured AI provider is permitted to process this request's data sensitivity."
                }
            )
    }

    fun configuredProviderIds(): List<String> = providers.map { it.id }

    fun hasReadyProvider(): Boolean = providers.any { it.isReady }

    fun hasReadyLocalProvider(): Boolean = providers.any { it.isLocal && it.isReady }

    fun hasReadyOnlineProvider(): Boolean = providers.any { !it.isLocal && it.isReady }
}
