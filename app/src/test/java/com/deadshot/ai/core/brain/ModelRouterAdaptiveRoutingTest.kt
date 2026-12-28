package com.deadshot.ai.core.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRouterAdaptiveRoutingTest {
    private class FakeProvider(
        override val id: String,
        override val isLocal: Boolean,
        override val supportsPersonalData: Boolean = true,
        override val supportsImages: Boolean = false,
        override val isReady: Boolean = true
    ) : ModelProvider {
        override suspend fun generate(request: ModelRequest): Result<ModelResponse> =
            Result.success(ModelResponse("ok", id))
    }

    private val local = FakeProvider("local-qwen3-1.7b", isLocal = true)
    private val cloud = FakeProvider("google-gemini-interactions", isLocal = false)

    @Test
    fun autoKeepsQwenFirstEvenWhenCloudHasLowerMeasuredLatency() {
        val router = ModelRouter(
            providers = listOf(cloud, local),
            networkAvailable = { true },
            latencyMillis = { id -> if (id == local.id) 1_400L else 320L }
        )

        assertEquals(
            listOf(local, cloud),
            router.candidates(ModelRequest("public hello", sensitivity = DataSensitivity.PUBLIC))
        )
    }

    @Test
    fun autoKeepsPersonalDataCloudFallbackWhenKeyIsConfigured() {
        val connectedCloud = FakeProvider(cloud.id, isLocal = false, supportsPersonalData = true)
        val router = ModelRouter(providers = listOf(local, connectedCloud), networkAvailable = { true })

        assertEquals(
            listOf(local, connectedCloud),
            router.candidates(ModelRequest("private chat", sensitivity = DataSensitivity.PERSONAL))
        )
    }

    @Test
    fun autoUsesConnectedCloudAsSecondaryForPersonalRequests() {
        val router = ModelRouter(providers = listOf(local, cloud), networkAvailable = { true })

        assertEquals(
            listOf(local, cloud),
            router.candidates(ModelRequest("personal chat", sensitivity = DataSensitivity.PERSONAL))
        )
    }

    @Test
    fun offlineModeExcludesEveryCloudProvider() {
        val router = ModelRouter(
            providers = listOf(local, cloud),
            networkAvailable = { false }
        )

        val candidates = router.candidates(ModelRequest("hello", providerMode = ProviderMode.AUTO))

        assertEquals(listOf(local), candidates)
    }

    @Test
    fun confidentialRequestsUseVerifiedCloudFallbackWhenConfigured() {
        val router = ModelRouter(
            providers = listOf(local, cloud),
            networkAvailable = { true }
        )

        val candidates = router.candidates(
            ModelRequest("credential-like content", sensitivity = DataSensitivity.CONFIDENTIAL)
        )

        assertEquals(listOf(local, cloud), candidates)
        assertTrue(candidates.first().isLocal)
    }

    @Test
    fun cloudOnlyConfidentialRequestUsesConnectedProvider() {
        val router = ModelRouter(
            providers = listOf(local, cloud),
            networkAvailable = { true }
        )

        assertEquals(
            listOf(cloud),
            router.candidates(ModelRequest("credential-like content", sensitivity = DataSensitivity.CONFIDENTIAL, providerMode = ProviderMode.CLOUD_ONLY))
        )
        val available = router.route(ModelRequest("credential-like content", sensitivity = DataSensitivity.CONFIDENTIAL, providerMode = ProviderMode.CLOUD_ONLY)) as ModelRouteResult.Available
        assertEquals(cloud, available.provider)
    }

    @Test
    fun confidentialAutoUsesCloudWhenLocalResourcesAreDeferred() {
        val router = ModelRouter(
            providers = listOf(local, cloud),
            networkAvailable = { true },
            localInferenceAdmitted = { false }
        )
        val available = router.route(
            ModelRequest("credential-like content", sensitivity = DataSensitivity.CONFIDENTIAL)
        ) as ModelRouteResult.Available
        assertEquals(cloud, available.provider)
    }

    @Test
    fun publicAutoUsesCloudWhenQwenIsNotReady() {
        val unavailableLocal = FakeProvider(local.id, isLocal = true, isReady = false)
        val router = ModelRouter(
            providers = listOf(unavailableLocal, cloud),
            networkAvailable = { true }
        )

        assertEquals(
            listOf(cloud),
            router.candidates(ModelRequest("public request", sensitivity = DataSensitivity.PUBLIC))
        )
    }

    @Test
    fun autoKeepsPersonalDataLocalWhenOnlineProviderHasNoKey() {
        val noKey = FakeProvider(cloud.id, isLocal = false, supportsPersonalData = false)
        val router = ModelRouter(providers = listOf(local, noKey), networkAvailable = { true })

        assertEquals(
            listOf(local),
            router.candidates(ModelRequest("private chat", sensitivity = DataSensitivity.PERSONAL))
        )
    }

    @Test
    fun resourcePressureUsesCloudAndDefersLocalInferenceForAuto() {
        val router = ModelRouter(
            providers = listOf(local, cloud),
            networkAvailable = { true },
            localInferenceAdmitted = { false }
        )
        assertEquals(listOf(cloud), router.candidates(ModelRequest("hello", DataSensitivity.PERSONAL)))
    }

    @Test
    fun explicitLocalOnlyDoesNotFallbackDuringResourcePressure() {
        val router = ModelRouter(
            providers = listOf(local, cloud),
            networkAvailable = { true },
            localInferenceAdmitted = { false }
        )
        assertTrue(router.candidates(ModelRequest("hello", providerMode = ProviderMode.LOCAL_ONLY)).isEmpty())
    }



    @Test
    fun resourceAdmittedLocalBrainRemainsAheadOfFasterCloud() {
        val router = ModelRouter(
            providers = listOf(cloud, local),
            networkAvailable = { true },
            localInferenceAdmitted = { true },
            latencyMillis = { id -> if (id == local.id) 1_200L else 100L }
        )
        assertEquals(listOf(local, cloud), router.candidates(ModelRequest("hello", DataSensitivity.PERSONAL)))
    }

    @Test
    fun autoSelectsImageCapableCloudWhenLocalBrainCannotProcessImages() {
        val visionCloud = FakeProvider(
            "google-gemini-vision",
            isLocal = false,
            supportsImages = true
        )
        val router = ModelRouter(providers = listOf(local, visionCloud), networkAvailable = { true })

        assertEquals(
            listOf(visionCloud),
            router.candidates(
                ModelRequest(
                    "describe image",
                    sensitivity = DataSensitivity.PUBLIC,
                    image = ModelImage("image/jpeg", byteArrayOf(1, 2, 3))
                )
            )
        )
    }

    @Test
    fun cloudOnlyStillSelectsOnlyCloud() {
        val router = ModelRouter(
            providers = listOf(local, cloud),
            networkAvailable = { true }
        )

        assertEquals(
            listOf(cloud),
            router.candidates(
                ModelRequest(
                    "supplementary public research",
                    sensitivity = DataSensitivity.PUBLIC,
                    providerMode = ProviderMode.CLOUD_ONLY
                )
            )
        )
    }

    @Test
    fun confidentialAutoStaysLocalWhenTheConfiguredCloudPolicyIsDisabled() {
        val restrictedCloud = FakeProvider(cloud.id, isLocal = false, supportsPersonalData = false)
        val router = ModelRouter(
            providers = listOf(local, restrictedCloud),
            networkAvailable = { true }
        )

        assertEquals(
            listOf(local),
            router.candidates(
                ModelRequest("credential-like content", sensitivity = DataSensitivity.CONFIDENTIAL)
            )
        )
    }

}
