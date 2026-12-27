package com.deadshot.ai.core.media

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaWorkerSignerTest {
    @Test fun signsTheSameCanonicalRequestAsWorker() {
        val signer = HmacMediaWorkerRequestSigner(MediaWorkerSecretProvider { ByteArray(32) { 7 } })
        val signature = signer.sign("1700000000", "POST", "/v1/jobs", 1234L)
        assertEquals(64, signature.length)
        assertEquals(signature, signer.sign("1700000000", "post", "/v1/jobs", 1234L))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsShortSecrets() {
        HmacMediaWorkerRequestSigner(MediaWorkerSecretProvider { ByteArray(8) })
            .sign("1700000000", "GET", "/v1/jobs/abc", 0)
    }
}
