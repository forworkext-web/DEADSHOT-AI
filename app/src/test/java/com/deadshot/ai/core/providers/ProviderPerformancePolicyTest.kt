package com.deadshot.ai.core.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderPerformancePolicyTest {
    private val fingerprint = "d2387ca2dbfee2ffabce7120d3770dadca0b293052bc2f0e138fdc940d9bc7b5"

    @Test fun freshMeasurementForSameModelIsUsed() {
        assertEquals(
            1_200L,
            ProviderPerformancePolicy.cachedLatencyMillis(
                fingerprint, fingerprint, 1_000L, 2_000L, 1_200L, 30_000L
            )
        )
    }

    @Test fun staleMeasurementIsIgnored() {
        assertNull(
            ProviderPerformancePolicy.cachedLatencyMillis(
                fingerprint, fingerprint, 1_000L, 31_001L, 1_200L, 30_000L
            )
        )
    }

    @Test fun anotherModelFingerprintCannotReuseOldLatency() {
        assertNull(
            ProviderPerformancePolicy.cachedLatencyMillis(
                "model-new-123", fingerprint, 1_000L, 2_000L, 1_200L, 30_000L
            )
        )
    }

    @Test fun futureOrInvalidMeasurementsAreIgnored() {
        assertNull(ProviderPerformancePolicy.cachedLatencyMillis(
            fingerprint, fingerprint, 2_000L, 1_000L, 1_200L, 30_000L
        ))
        assertNull(ProviderPerformancePolicy.cachedLatencyMillis(
            fingerprint, fingerprint, 1_000L, 2_000L, 0L, 30_000L
        ))
    }
}
