package com.example.blood

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BloodNavigationRequestTest {
    @Test
    fun addsHttpsToBareDomain() {
        assertEquals(
            "https://kaspa.org/",
            BloodNavigationRequest.normalize("kaspa.org/")
        )
    }

    @Test
    fun preservesExplicitHttpsUrl() {
        assertEquals(
            "https://kaspa.org/docs",
            BloodNavigationRequest.normalize("https://kaspa.org/docs")
        )
    }

    @Test
    fun preservesHttpForExplicitHttpUrl() {
        assertEquals(
            "http://example.com/",
            BloodNavigationRequest.normalize("http://example.com")
        )
    }

    @Test
    fun rejectsNonWebSchemes() {
        assertNull(BloodNavigationRequest.normalize("javascript:alert(1)"))
        assertNull(BloodNavigationRequest.normalize("file:///etc/passwd"))
        assertNull(BloodNavigationRequest.normalize("content://provider/item"))
    }

    @Test
    fun rejectsCredentialsAndMalformedDestinations() {
        assertNull(BloodNavigationRequest.normalize("https://user:pass@example.com"))
        assertNull(BloodNavigationRequest.normalize("https://"))
        assertNull(BloodNavigationRequest.normalize("not a website"))
    }
}
