package com.deadshot.ai.core.skills

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BrowserPageReaderPolicyTest {
    @Test fun permitsPublicHttpsEndpoint() {
        val url = PublicWebUrlPolicy.validate("https://1.1.1.1/")
        assertEquals("https", url.protocol)
    }

    @Test fun rejectsLocalAndPrivateAddresses() {
        assertThrows(IllegalArgumentException::class.java) {
            PublicWebUrlPolicy.validate("https://127.0.0.1/")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PublicWebUrlPolicy.validate("https://10.0.0.8/")
        }
    }

    @Test fun rejectsCredentialsAndNonHttpsSchemes() {
        assertThrows(IllegalArgumentException::class.java) {
            PublicWebUrlPolicy.validate("http://1.1.1.1/")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PublicWebUrlPolicy.validate("https://user:pass@1.1.1.1/")
        }
    }
}
