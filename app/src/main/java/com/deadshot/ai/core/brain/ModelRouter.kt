package com.deadshot.ai.core.brain

/**
 * Qwen3 is the single assistant brain. AUTO is local-only; cloud inference is
 * available only when a caller explicitly selects CLOUD_ONLY for a supplementary task.
 */
class ModelRouter(
    providers: List<ModelProvider> = emptyList(),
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
                (request.image == null || provider.supportsImages) &&
                when (request.providerMode) {
                    ProviderMode.LOCAL_ONLY -> provider.isLocal
                    ProviderMode.CLOUD_ONLY -> !provider.isLocal
                    // AUTO always preserves Qwen3 as the sole default assistant brain.
                    ProviderMode.AUTO -> provider.isLocal
                } &&
                when (request.sensitivity) {
                    DataSensitivity.PUBLIC -> true
                    DataSensitivity.PERSONAL -> provider.isLocal || provider.supportsPersonalData
                    DataSensitivity.CONFIDENTIAL -> provider.isLocal
                }
        }
        if (eligible.size < 2) return eligible

        // Preserve the runtime's safe local-first order until every eligible
        // provider has a valid measurement. Never ping or benchmark per prompt.
        val measurements = eligible.map { provider ->
            runCatching { latencyMillis(provider.id) }.getOrNull()?.takeIf { it > 0L }
        }
        if (measurements.any { it == null }) return eligible
        return eligible.zip(measurements)
            .sortedBy { (_, latency) -> latency ?: Long.MAX_VALUE }
            .map { (provider, _) -> provider }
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
                        "Automatic chat routing keeps Qwen3-1.7B as the Master Brain. Load the local model; cloud providers are available only for explicitly requested supplementary tasks."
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
