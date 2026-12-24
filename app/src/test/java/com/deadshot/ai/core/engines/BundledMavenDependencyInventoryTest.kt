package com.deadshot.ai.core.engines

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledMavenDependencyInventoryTest {
    @Test fun parsesOnlyBuildGeneratedPinnedRuntimeCoordinates() {
        val json = """{
            "schemaVersion":1,
            "source":"Gradle resolved Android runtime dependency graph",
            "configuration":"debugRuntimeClasspath+releaseRuntimeClasspath",
            "dependencyCount":2,
            "dependencies":[
                {"group":"androidx.core","artifact":"core-ktx","version":"1.15.0"},
                {"group":"com.google.guava","artifact":"listenablefuture","version":"1.0"}
            ]
        }""".trimIndent()

        val dependencies = BundledMavenDependencyInventory.parse(
            ByteArrayInputStream(json.toByteArray(Charsets.UTF_8))
        )

        assertEquals(2, dependencies.size)
        assertEquals(
            listOf("androidx.core:core-ktx:1.15.0", "com.google.guava:listenablefuture:1.0"),
            dependencies.map { "${it.group}:${it.artifact}:${it.version}" }
        )
    }

    @Test fun rejectsWrongSourceConfigurationAndMismatchedCounts() {
        val validPrefix = """{
            "schemaVersion":1,
            "source":"Gradle resolved Android runtime dependency graph",
            "configuration":"debugRuntimeClasspath+releaseRuntimeClasspath",
            "dependencyCount":1,
            "dependencies":[{"group":"androidx.core","artifact":"core-ktx","version":"1.15.0"}]
        }"""
        assertTrue(parseFails(validPrefix.replace("debugRuntimeClasspath+releaseRuntimeClasspath", "compileClasspath")))
        assertTrue(parseFails(validPrefix.replace("Gradle resolved Android runtime dependency graph", "model generated")))
        assertTrue(parseFails(validPrefix.replace("\"dependencyCount\":1", "\"dependencyCount\":2")))
        assertTrue(parseFails(validPrefix.replace("\"schemaVersion\":1", "\"schemaVersion\":2")))
    }

    @Test fun rejectsDuplicateAndDynamicCoordinates() {
        val duplicate = """{
            "schemaVersion":1,
            "source":"Gradle resolved Android runtime dependency graph",
            "configuration":"debugRuntimeClasspath+releaseRuntimeClasspath",
            "dependencyCount":2,
            "dependencies":[
                {"group":"org.example","artifact":"sample","version":"1.0"},
                {"group":"org.example","artifact":"sample","version":"1.0"}
            ]
        }"""
        val dynamic = duplicate
            .replace("\"dependencyCount\":2", "\"dependencyCount\":1")
            .replace(",\n                {\"group\":\"org.example\",\"artifact\":\"sample\",\"version\":\"1.0\"}", "")
            .replace("\"version\":\"1.0\"", "\"version\":\"1.+\"")
        assertTrue(parseFails(duplicate))
        assertTrue(parseFails(dynamic))
    }

    private fun parseFails(json: String): Boolean =
        runCatching {
            BundledMavenDependencyInventory.parse(ByteArrayInputStream(json.toByteArray(Charsets.UTF_8)))
        }.isFailure
}
