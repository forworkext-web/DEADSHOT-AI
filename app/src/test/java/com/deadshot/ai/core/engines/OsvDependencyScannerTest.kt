package com.deadshot.ai.core.engines

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OsvDependencyScannerTest {
    @Test fun parsesOnlyPinnedSimpleMavenCoordinates() {
        val dependency = EngineMavenDependency.parse("androidx.core:core-ktx:1.15.0")
        assertEquals("androidx.core:core-ktx", dependency.osvPackageName)
        assertEquals("1.15.0", dependency.version)
    }

    @Test fun rejectsDynamicRangesAndMalformedCoordinates() {
        listOf(
            "org.example:sample:+", "org.example:sample:1.+",
            "org.example:sample:[1.0,2.0)", "org.example:sample",
            "org.example:sample:1.0:debug", "bad group:sample:1.0",
            "org.example:sample:2.0-SNAPSHOT", "org.example:sample:latest.release"
        ).forEach { coordinate ->
            assertFalse(runCatching { EngineMavenDependency.parse(coordinate) }.isSuccess)
        }
    }

    @Test fun scanMapsOSVBatchResultsToTheCorrectDependencyAndDeduplicates() = runBlocking {
        var sent: List<EngineMavenDependency> = emptyList()
        val scanner = OsvDependencyScanner(
            transport = OsvQueryBatchTransport { dependencies ->
                sent = dependencies
                listOf(
                    listOf(OsvVulnerabilityId("GHSA-abcd-1234-efgh", "2026-01-01T00:00:00Z")),
                    emptyList()
                )
            },
            now = { 1234L }
        )
        val first = EngineMavenDependency.parse("org.example:alpha:1.0.0")
        val second = EngineMavenDependency.parse("org.example:beta:2.0.0")
        val report = scanner.scan(listOf(first, second, first))
        assertEquals(2, sent.size)
        assertEquals(2, report.scannedCount)
        assertEquals(1, report.vulnerableCount)
        assertEquals(1, report.vulnerabilityCount)
        assertEquals("GHSA-abcd-1234-efgh", report.findings[0].vulnerabilities.single().id)
        assertTrue(report.findings[1].vulnerabilities.isEmpty())
        assertEquals(1234L, report.queriedAtEpochMillis)
    }

    @Test fun scanSplitsLargeInventoryIntoBoundedOSVBatches() = runBlocking {
        val batchSizes = mutableListOf<Int>()
        val dependencies = List(205) { index ->
            EngineMavenDependency.parse("org.example:artifact$index:1.0.0")
        }
        val scanner = OsvDependencyScanner(
            transport = OsvQueryBatchTransport { batch ->
                batchSizes += batch.size
                List(batch.size) { emptyList() }
            }
        )

        val report = scanner.scan(dependencies)

        assertEquals(listOf(100, 100, 5), batchSizes)
        assertEquals(205, report.scannedCount)
        assertEquals(205, report.findings.size)
    }

    @Test fun rejectsEmptyOversizedAndMismatchedBatchResults() = runBlocking {
        val scanner = OsvDependencyScanner(transport = OsvQueryBatchTransport { emptyList() })
        val dependency = EngineMavenDependency.parse("org.example:alpha:1.0.0")
        assertFalse(runCatching { scanner.scan(emptyList()) }.isSuccess)
        assertFalse(runCatching { scanner.scan(listOf(dependency)) }.isSuccess)
        assertFalse(runCatching {
            scanner.scan(List(OsvDependencyScanner.MAX_DEPENDENCIES + 1) { dependency })
        }.isSuccess)
    }
}
