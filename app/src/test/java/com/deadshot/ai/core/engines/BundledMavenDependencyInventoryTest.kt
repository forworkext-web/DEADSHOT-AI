package com.deadshot.ai.core.engines

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledMavenDependencyInventoryTest {
    private val prefix = """
        {
          "schemaVersion": 1,
          "source": "Gradle resolved Android runtime dependency graph",
          "configuration": "debugRuntimeClasspath+releaseRuntimeClasspath",
          "dependencyCount": 2,
          "dependencies": [
            {"group":"androidx.core","artifact":"core-ktx","version":"1.15.0"},
            {"group":"com.google.guava","artifact":"listenablefuture","version":"1.0"}
          ]
        }
    """.trimIndent()

    @Test fun parsesExactGradleResolvedCoordinates() {
        val parsed = BundledMavenDependencyInventory.parse(
            ByteArrayInputStream(prefix.toByteArray(Charsets.UTF_8))
        )
        assertEquals(
            listOf("androidx.core:core-ktx:1.15.0", "com.google.guava:listenablefuture:1.0"),
            parsed.map { "${it.group}:${it.artifact}:${it.version}" }
        )
    }

    @Test fun rejectsWrongSourceConfigurationOrCount() {
        assertTrue(parseFails(prefix.replace("debugRuntimeClasspath+releaseRuntimeClasspath", "compileClasspath")))
        assertTrue(parseFails(prefix.replace("Gradle resolved Android runtime dependency graph", "model-generated")))
        assertTrue(parseFails(prefix.replace("\"dependencyCount\": 2", "\"dependencyCount\": 3")))
    }

    @Test fun rejectsDuplicatesAndDynamicVersions() {
        val duplicate = prefix.replace(
            "\"dependencyCount\": 2",
            "\"dependencyCount\": 3"
        ).replace(
            "\"version\":\"1.0\"",
            "\"version\":\"1.0\"}, {\\\"group\\\":\\\"com.google.guava\\\",\\\"artifact\\\":\\\"listenablefuture\\\",\\\"version\\\":\\\"1.0\\\""
        )
        assertTrue(parseFails(duplicate))
        val dynamic = prefix.replace("\"version\":\"1.0\"", "\"version\":\"1.+\"")
        assertTrue(parseFails(dynamic))
    }

    private fun parseFails(value: String): Boolean = runCatching {
        BundledMavenDependencyInventory.parse(ByteArrayInputStream(value.toByteArray(Charsets.UTF_8)))
    }.isFailure
}
