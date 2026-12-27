package com.deadshot.ai.core.engines

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Small app-private metadata store for engine candidates and active-version pointers.
 * It stores only provenance/manifest metadata; downloaded code and artifacts remain
 * in separately verified engine storage.
 */
class SharedPreferencesEngineRegistryPersistence(context: Context) : EngineRegistryPersistence {
    private val preferences = context.applicationContext.getSharedPreferences(
        "deadshot_engine_registry_v1",
        Context.MODE_PRIVATE
    )

    override fun load(): EngineRegistrySnapshot {
        val raw = preferences.getString(KEY_SNAPSHOT, null) ?: return EngineRegistrySnapshot()
        require(raw.length <= MAX_SERIALIZED_CHARS) { "Stored engine registry exceeds its size limit." }
        val root = JSONObject(raw)
        require(root.optInt("schema", 0) == SCHEMA_VERSION) { "Stored engine registry schema is unsupported." }
        val rows = root.optJSONArray("candidates") ?: JSONArray()
        require(rows.length() <= MAX_CANDIDATES) { "Stored engine registry contains too many candidates." }
        val candidates = buildList {
            for (index in 0 until rows.length()) {
                val item = rows.optJSONObject(index)
                    ?: throw IllegalArgumentException("Stored engine registry contains an invalid candidate.")
                add(
                    EngineDescriptor(
                        id = item.optString("id"),
                        version = item.optString("version"),
                        platform = item.optString("platform"),
                        minSdk = item.optInt("minSdk", -1),
                        supportedAbis = item.optJSONArray("supportedAbis").stringSet(),
                        capabilities = item.optJSONArray("capabilities").stringSet(),
                        sourceUrl = item.optString("sourceUrl"),
                        sourceRevision = item.optString("sourceRevision"),
                        licenseSpdx = item.optString("licenseSpdx"),
                        artifactSha256 = item.optString("artifactSha256"),
                        dependencies = item.optJSONArray("dependencies").stringSet(),
                        permissions = item.optJSONArray("permissions").stringSet()
                    )
                )
            }
        }
        val activeObject = root.optJSONObject("activeVersions") ?: JSONObject()
        val active = linkedMapOf<String, String>()
        val keys = activeObject.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            active[key] = activeObject.optString(key)
        }
        return EngineRegistrySnapshot(candidates, active)
    }

    override fun save(snapshot: EngineRegistrySnapshot) {
        require(snapshot.candidates.size <= MAX_CANDIDATES) {
            "Engine registry candidate count exceeds its limit."
        }
        val root = JSONObject()
            .put("schema", SCHEMA_VERSION)
            .put("candidates", JSONArray().apply {
                snapshot.candidates.forEach { descriptor ->
                    descriptor.validate()
                    put(
                        JSONObject()
                            .put("id", descriptor.id)
                            .put("version", descriptor.version)
                            .put("platform", descriptor.platform)
                            .put("minSdk", descriptor.minSdk)
                            .put("supportedAbis", JSONArray(descriptor.supportedAbis.sorted()))
                            .put("capabilities", JSONArray(descriptor.capabilities.sorted()))
                            .put("sourceUrl", descriptor.sourceUrl)
                            .put("sourceRevision", descriptor.sourceRevision)
                            .put("licenseSpdx", descriptor.licenseSpdx)
                            .put("artifactSha256", descriptor.artifactSha256)
                            .put("dependencies", JSONArray(descriptor.dependencies.sorted()))
                            .put("permissions", JSONArray(descriptor.permissions.sorted()))
                    )
                }
            })
            .put("activeVersions", JSONObject().apply {
                snapshot.activeVersions.toSortedMap().forEach { (id, version) -> put(id, version) }
            })
        val encoded = root.toString()
        require(encoded.length <= MAX_SERIALIZED_CHARS) { "Engine registry snapshot exceeds its size limit." }
        check(preferences.edit().putString(KEY_SNAPSHOT, encoded).commit()) {
            "Could not persist the engine registry."
        }
    }

    private fun JSONArray?.stringSet(): Set<String> {
        if (this == null) return emptySet()
        require(length() <= MAX_ITEMS_PER_FIELD) { "Engine registry manifest field exceeds its item limit." }
        return buildSet {
            for (index in 0 until length()) {
                val value = optString(index)
                require(value.isNotBlank()) { "Engine registry manifest contains a blank entry." }
                add(value)
            }
        }
    }

    companion object {
        private const val KEY_SNAPSHOT = "snapshot"
        private const val SCHEMA_VERSION = 1
        private const val MAX_CANDIDATES = 128
        private const val MAX_ITEMS_PER_FIELD = 64
        private const val MAX_SERIALIZED_CHARS = 256 * 1024
    }
}
