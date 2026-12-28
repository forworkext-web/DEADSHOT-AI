package com.deadshot.ai.core.brain

/**
 * Local-first routing across the Qwen Master Brain and the explicitly enabled Gemini provider.
 *
 * AUTO is local-first: Qwen remains the Master Brain and is attempted first. A verified
 * online provider is a bounded fallback when the key and model have passed a live probe,
 * the network is ready, and the provider supports the request modality. PERSONAL and CONFIDENTIAL context may use a verified Gemini fallback when configured.
 */
class ModelRouter(
    providers: List<ModelProvider> = emptyList(),
    private val networkAvailable: () -> Boolean = { true },
    private val localInferenceAdmitted: () -> Boolean = { true },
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

    /** Returns providers in failover order, constrained by mode, readiness and data policy. */
    fun candidates(request: ModelRequest): List<ModelProvider> {
        val snapshot = providers
        val eligible = snapshot.filter { provider ->
            provider.isReady &&
                (!provider.isLocal || runCatching { localInferenceAdmitted() }.getOrDefault(false)) &&
                (provider.isLocal || runCatching { networkAvailable() }.getOrDefault(false)) &&
                (request.image == null || (
                    provider.supportsImages &&
                        (provider.isLocal || (
                            request.providerMode == ProviderMode.CLOUD_ONLY &&
                                request.sensitivity != DataSensitivity.CONFIDENTIAL
                            ))
                    )) &&
                when (request.providerMode) {
                    ProviderMode.LOCAL_ONLY -> provider.isLocal
                    ProviderMode.CLOUD_ONLY -> !provider.isLocal
                    ProviderMode.AUTO -> true
                } &&
                when (request.sensitivity) {
                    DataSensitivity.PUBLIC -> true
                    DataSensitivity.PERSONAL -> provider.isLocal || provider.supportsPersonalData
                    // Verified online providers may process confidential data when the owner configured an API key.
                    DataSensitivity.CONFIDENTIAL -> provider.isLocal || provider.supportsPersonalData
                }
        }

        // AUTO always tries a ready local Master Brain first. A permitted online provider
        // remains a bounded fallback and can never overtake Qwen due to a lower latency score.
        // Image bytes are stricter: cloud vision requires explicit CLOUD_ONLY, and confidential
        // images never leave the device.
        return eligible.sortedWith(
            compareBy<ModelProvider> {
                if (request.providerMode != ProviderMode.AUTO) 0
                else {
                    val localAdmitted = runCatching { localInferenceAdmitted() }.getOrDefault(false)
                    if (it.isLocal == localAdmitted) 0 else 1
                }
            }
                .thenBy { runCatching { latencyMillis(it.id) }.getOrNull()?.takeIf { value -> value > 0L } ?: Long.MAX_VALUE }
        )
    }

    fun route(request: ModelRequest): ModelRouteResult {
        val snapshot = providers
        val eligible = candidates(request).firstOrNull()
        return eligible?.let { ModelRouteResult.Available(it) }
            ?: ModelRouteResult.Unavailable(
                when {
                    request.image != null && request.providerMode == ProviderMode.AUTO &&
                        snapshot.any { it.isReady && !it.isLocal && it.supportsImages } ->
                        "Automatic cloud image routing is disabled. Select CLOUD_ONLY explicitly for non-confidential image analysis."
                    request.providerMode == ProviderMode.CLOUD_ONLY &&
                        snapshot.none { !it.isLocal && it.isReady } ->
                        "Optional cloud provider is not configured or ready. Add and verify a Gemini API key in Security."
                    request.image != null && request.providerMode != ProviderMode.LOCAL_ONLY &&
                        snapshot.none { it.isReady && !it.isLocal && it.supportsImages } ->
                        "No ready image-capable provider is available. Qwen3-1.7B is text-only."
                    request.providerMode == ProviderMode.LOCAL_ONLY &&
                        snapshot.any { it.isReady && it.isLocal } ->
                        "Local Qwen inference is deferred because current RAM, thermal or battery conditions do not admit model execution."
                    request.providerMode == ProviderMode.LOCAL_ONLY &&
                        snapshot.none { it.isReady && it.isLocal } ->
                        "Local Qwen3 is not ready or current RAM/thermal/battery conditions do not admit inference. Install/load Qwen3 or release device resources and retry."
                    request.providerMode == ProviderMode.AUTO && snapshot.any { it.isLocal && it.isReady } ->
                        "Qwen is temporarily deferred by device resource pressure and no verified online provider is ready."
                    request.providerMode == ProviderMode.AUTO ->
                        "No eligible provider is ready. Load Qwen3-1.7B or connect a verified online provider."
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
