package com.deadshot.ai.core.brain

/**
 * Local-first routing across the Qwen Master Brain and the explicitly enabled Gemini provider.
 *
 * AUTO candidates are local-only and select Qwen for ordinary chat and device work.
 * The higher-level brain orchestrator may separately request CLOUD_ONLY for an
 * eligible complex research task, after checking network, provider readiness and
 * data sensitivity. This keeps routine/offline work local while allowing deliberate
 * hybrid research. CONFIDENTIAL is never cloud-eligible.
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

    /** Returns providers in failover order, constrained by mode, readiness and data policy. */
    fun candidates(request: ModelRequest): List<ModelProvider> {
        val snapshot = providers
        val eligible = snapshot.filter { provider ->
            provider.isReady &&
                (request.providerMode != ProviderMode.AUTO || provider.isLocal) &&
                (provider.isLocal || runCatching { networkAvailable() }.getOrDefault(false)) &&
                (request.image == null || provider.supportsImages) &&
                when (request.providerMode) {
                    ProviderMode.LOCAL_ONLY -> provider.isLocal
                    ProviderMode.CLOUD_ONLY -> !provider.isLocal
                    ProviderMode.AUTO -> true
                } &&
                when (request.sensitivity) {
                    DataSensitivity.PUBLIC -> true
                    DataSensitivity.PERSONAL -> provider.isLocal || provider.supportsPersonalData
                    DataSensitivity.CONFIDENTIAL -> provider.isLocal
                }
        }

        // AUTO has a strict local trust boundary. Latency only orders providers
        // within the eligible boundary; Gemini requires explicit CLOUD_ONLY selection.
        return eligible.sortedWith(
            compareBy<ModelProvider> { if (request.providerMode == ProviderMode.AUTO && it.isLocal) 0 else 1 }
                .thenBy { runCatching { latencyMillis(it.id) }.getOrNull()?.takeIf { value -> value > 0L } ?: Long.MAX_VALUE }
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
                        "Optional cloud provider is not configured or ready. Add and verify a Gemini API key in Security."
                    request.providerMode == ProviderMode.CLOUD_ONLY &&
                        request.sensitivity == DataSensitivity.PERSONAL &&
                        snapshot.any { !it.isLocal && it.isReady } ->
                        "Personal data is not approved for the connected online provider. Enable the explicit privacy consent first."
                    request.image != null && request.providerMode != ProviderMode.LOCAL_ONLY &&
                        snapshot.none { it.isReady && !it.isLocal && it.supportsImages } ->
                        "No ready image-capable provider is available. Qwen3-1.7B is text-only."
                    request.providerMode == ProviderMode.LOCAL_ONLY &&
                        snapshot.none { it.isReady && it.isLocal } ->
                        "Local Qwen3 is not loaded. Install and load Qwen3-1.7B in Security."
                    request.sensitivity == DataSensitivity.CONFIDENTIAL ->
                        "Confidential requests are device-only. Load Qwen3-1.7B to process this message locally."
                    request.sensitivity == DataSensitivity.PERSONAL &&
                        snapshot.any { !it.isLocal && it.isReady } ->
                        "Qwen is unavailable and cloud fallback is blocked because personal-data sharing is not enabled. Enable it in Security or load Qwen locally."
                    request.providerMode == ProviderMode.AUTO ->
                        "No eligible local provider is ready. Load Qwen3-1.7B for offline work, or explicitly select the Gemini online provider for public online tasks."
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
