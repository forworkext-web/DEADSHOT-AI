package com.deadshot.ai.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EvidenceSourceHostTest {
    @Test fun siblingSubdomainsResolveToOnePublisherDomain() {
        assertEquals(
            EvidenceSourceHost.fromUrl("https://journal-a.example.org/article"),
            EvidenceSourceHost.fromUrl("https://journal-b.example.org/article")
        )
        assertEquals(
            EvidenceSourceHost.fromUrl("https://journal-a.publisher.co.uk/article"),
            EvidenceSourceHost.fromUrl("https://journal-b.publisher.co.uk/article")
        )
    }

    @Test fun doiResolverUsesRegistrantPrefixForSourceIdentity() {
        assertEquals(
            EvidenceSourceHost.fromUrl("https://doi.org/10.1234/first-paper"),
            EvidenceSourceHost.fromUrl("https://doi.org/10.1234/second-paper")
        )
        assertTrueDifferent(
            EvidenceSourceHost.fromUrl("https://doi.org/10.1234/first-paper"),
            EvidenceSourceHost.fromUrl("https://doi.org/10.5678/second-paper")
        )
    }

    @Test fun nonHttpsAndCredentialBearingUrlsAreRejected() {
        assertNull(EvidenceSourceHost.fromUrl("http://journal.example.org/article"))
        assertNull(EvidenceSourceHost.fromUrl("https://user:pass@journal.example.org/article"))
        assertNull(EvidenceSourceHost.fromUrl("https://doi.org/not-a-doi"))
    }

    private fun assertTrueDifferent(first: String?, second: String?) {
        assertNotNull(first)
        assertNotNull(second)
        assertTrue(first != second)
    }
}
