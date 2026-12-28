package com.deadshot.ai.core.engines

/** Persisted candidate and activation metadata. Artifact bytes are never stored here. */
data class EngineRegistrySnapshot(
    val candidates: List<EngineDescriptor> = emptyList(),
    val activeVersions: Map<String, String> = emptyMap()
)

interface EngineRegistryPersistence {
    fun load(): EngineRegistrySnapshot
    fun save(snapshot: EngineRegistrySnapshot)
}
