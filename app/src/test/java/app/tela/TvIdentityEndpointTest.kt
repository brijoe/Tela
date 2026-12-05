package app.tela

import app.tela.core.adb.tvIdentity
import app.tela.core.adb.quotedShell
import app.tela.core.model.TvEndpoint
import org.junit.Assert.*
import org.junit.Test

class TvIdentityEndpointTest {
    @Test fun `hardware identity remains stable when DHCP address changes`() {
        assertEquals(tvIdentity("sample-serial-1234", "192.168.1.2", 5555), tvIdentity("sample-serial-1234", "192.168.1.9", 5555))
        assertNotEquals(tvIdentity("sample-serial-1234", "192.168.1.2", 5555), tvIdentity("other-serial-5678", "192.168.1.2", 5555))
        assertFalse(tvIdentity("sample-serial-1234", "192.168.1.2", 5555).contains("sample-serial"))
    }
    @Test fun `unavailable identities use exact endpoint rather than fabricated serial`() {
        for (value in listOf(null, "", "unknown", "00000000", "null")) assertEquals("192.168.1.2:5555", tvIdentity(value, "192.168.1.2", 5555))
    }
    @Test fun `address parser accepts IPv4 hostname and bracketed IPv6`() {
        assertEquals(TvEndpoint("192.168.31.241", 5555), TvEndpoint.parse("192.168.31.241"))
        assertEquals(TvEndpoint("tv.local", 4321), TvEndpoint.parse("tv.local:4321"))
        assertEquals(TvEndpoint("fe80::1", 5555), TvEndpoint.parse("[fe80::1]:5555"))
    }
    @Test fun `invalid addresses never silently become default port`() {
        for (value in listOf("192.168.1.999", "tv:0", "tv:65536", "tv:abc", "tv:", "tv\nreboot", "tv;reboot", "http://tv", "fe80::1")) assertNull(value, TvEndpoint.parse(value))
    }
    @Test fun `shell arguments preserve spaces and quotes without expansion`() {
        assertEquals("'a'\\''b $(touch unexpected)'", quotedShell("a'b $(touch unexpected)"))
        assertTrue(runCatching { quotedShell("a\u0000b") }.isFailure)
    }
}
