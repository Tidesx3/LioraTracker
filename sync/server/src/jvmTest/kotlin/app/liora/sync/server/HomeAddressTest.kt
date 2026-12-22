package app.liora.sync.server

import app.liora.core.data.sync.PairingCode
import app.liora.core.data.sync.PairingResult.BadAddress.Reason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Addresses as people type them, and what's never sent unprotected. */
class HomeAddressTest {
    @Test
    fun addressesAreCompletedTheWayTheyreMeant() {
        assertEquals("http://192.168.1.10:5467", url("192.168.1.10"))
        assertEquals("http://192.168.1.10:5467", url(" 192.168.1.10:5467 "))
        assertEquals("http://192.168.1.10:8080", url("http://192.168.1.10:8080/"))
        assertEquals("http://liora:5467", url("liora"))
        assertEquals("http://homeserver.local:5467", url("Homeserver.local"))
        assertEquals("http://100.101.102.103:5467", url("100.101.102.103"))
        assertEquals("http://[fd12::1]:5467", url("[fd12::1]"))
        // With a scheme it's meant as it is.
        assertEquals("http://homeserver.local", url("http://homeserver.local"))
        assertEquals("https://liora.example.ts.net", url("https://liora.example.ts.net/"))
        assertEquals("https://liora.example.com", url("liora.example.com"))
        assertEquals("https://liora.example.com:8443", url("liora.example.com:8443"))
    }

    @Test
    fun plainHttpStaysAtHome() {
        assertEquals(Reason.NeedsHttps, refused("http://liora.example.com"))
        assertEquals(Reason.NeedsHttps, refused("http://8.8.8.8:5467"))
        assertEquals(Reason.NeedsHttps, refused("http://172.32.0.1"))
        // Tailscale's own network is encrypted.
        assertEquals("http://liora.example.ts.net:5467", url("http://liora.example.ts.net:5467"))
    }

    @Test
    fun otherThingsArentAddresses() {
        for (typed in listOf("", "   ", "ftp://192.168.1.10", "my server", "http://", "javascript:alert(1)")) {
            assertEquals(Reason.NotAnAddress, refused(typed), typed)
        }
    }

    @Test
    fun androidIsAskedForTheHomeNetworkOnly() {
        assertTrue(HomeAddress.parse("192.168.1.10").atHome)
        assertTrue(HomeAddress.parse("homeserver.local").atHome)
        assertTrue(HomeAddress.parse("https://10.0.0.5").atHome)
        assertFalse(HomeAddress.parse("https://liora.example.ts.net").atHome)
        assertFalse(HomeAddress.parse("liora.example.com").atHome)
    }

    @Test
    fun scannedCodesHoldAddressAndCode() {
        assertEquals(
            PairingCode("http://192.168.1.10:5467", "ABCD-EFGH"),
            HomeAddress.scanned("http://192.168.1.10:5467/pair#ABCD-EFGH"),
        )
        assertEquals(
            PairingCode("https://liora.example.ts.net", "ABCD-EFGH"),
            HomeAddress.scanned("https://liora.example.ts.net/pair#ABCD-EFGH"),
        )
        for (other in listOf(
            "https://example.com",
            "http://192.168.1.10:5467/pair",
            "WIFI:S:Home;;",
            "http://evil.com/pair#A",
        )) {
            assertNull(HomeAddress.scanned(other), other)
        }
    }

    private fun url(typed: String) = HomeAddress.parse(typed).url

    private fun refused(typed: String) = assertFailsWith<HomeAddress.Invalid> { HomeAddress.parse(typed) }.reason
}
