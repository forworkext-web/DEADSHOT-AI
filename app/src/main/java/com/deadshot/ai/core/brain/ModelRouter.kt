package com.deadshot.ai.core.brain

/**
 * Local-first routing across the Qwen Master Brain and explicitly enabled, verified Gemini/DeepSeek cloud providers.
 *
 * AUTO is local-first: Qwen remains the Master Brain and is attempted first. A verified
 * online provider is a bounded fallback when the key and model have passed a live probe,
 * the network is ready, and the provider supports the request modality. PUBLIC and PERSONAL context may use a verified cloud fallback when configured; CONFIDENTIAL context remains local-only.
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
                (request.requiredProviderId == null || provider.id == request.requiredProviderId) &&
                (!provider.isLocal || runCatching { localInferenceAdmitted() }.getOrDefault(false)) &&
                (provider.isLocal || runCatching { networkAvailable() }.getOrDefault(false)) &&
                (request.image == null || provider.supportsImages) &&
                (request.fileAttachments.isEmpty() || (provider.supportsFiles && request.providerMode == ProviderMode.CLOUD_ONLY && request.requiredProviderId == provider.id)) &&
                // An image in AUTO is never uploaded automatically; a user must request CLOUD_ONLY.
                (request.image == null || request.providerMode != ProviderMode.AUTO || provider.isLocal) &&
                when (request.providerMode) {
                    ProviderMode.LOCAL_ONLY -> provider.isLocal
                    ProviderMode.CLOUD_ONLY -> !provider.isLocal
                    ProviderMode.AUTO -> true
                } &&
                when (request.sensitivity) {
                    DataSensitivity.PUBLIC -> true
                    DataSensitivity.PERSONAL -> provider.isLocal || provider.supportsPersonalData
                    // Confidential content is never transmitted to cloud providers.
                    DataSensitivity.CONFIDENTIAL -> provider.isLocal
                }
        }

        // AUTO always tries a ready local Master Brain first. A permitted online provider
        // is retained as a fallback; it can never overtake Qwen due to a lower latency score.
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
                    request.fileAttachments.isNotEmpty() && (
                        request.providerMode != ProviderMode.CLOUD_ONLY ||
                            request.requiredProviderId.isNullOrBlank() ||
                            snapshot.none { it.id == request.requiredProviderId && it.isReady && it.supportsFiles }
                        ) ->
                        "DeepSeek document uploads require explicit CLOUD_ONLY routing pinned to a live-verified file-capable provider."
                    request.requiredProviderId != null && snapshot.none { it.id == request.requiredProviderId && it.isReady } ->
                        "The explicitly selected provider is not configured and live-verified. Open Security settings and verify it before retrying."
                    request.providerMode == ProviderMode.CLOUD_ONLY &&
                        snapshot.none { !it.isLocal && it.isReady } ->
                        "Optional cloud provider is not configured or ready. Add and verify a Gemini or DeepSeek API key in Security."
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
                        "No AI model is ready. Download and load Qwen3-1.7B or configure optional Gemini or DeepSeek cloud support."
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
