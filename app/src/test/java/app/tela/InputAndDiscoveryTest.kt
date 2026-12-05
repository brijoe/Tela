package app.tela

import app.tela.core.adb.nearbyIpv4Hosts
import app.tela.core.data.supportedTvText
import org.junit.Assert.*
import org.junit.Test

class InputAndDiscoveryTest {
    @Test fun `subnet scan excludes network broadcast and local host`() {
        val hosts = nearbyIpv4Hosts(byteArrayOf(192.toByte(), 168.toByte(), 31, 192.toByte()), 24)
        assertEquals(253, hosts.size)
        assertTrue(hosts.contains("192.168.31.241"))
        assertFalse(hosts.contains("192.168.31.192"))
        assertFalse(hosts.contains("192.168.31.0"))
        assertFalse(hosts.contains("192.168.31.255"))
    }

    @Test fun `narrow subnet does not scan addresses outside its prefix`() {
        val hosts = nearbyIpv4Hosts(byteArrayOf(192.toByte(), 168.toByte(), 31, 9), 29)
        assertEquals(listOf("192.168.31.10", "192.168.31.11", "192.168.31.12", "192.168.31.13", "192.168.31.14"), hosts)
    }

    @Test fun `large subnets stay bounded and point to point networks skip discovery`() {
        assertEquals(253, nearbyIpv4Hosts(byteArrayOf(10, 1, 2, 3), 8).size)
        assertTrue(nearbyIpv4Hosts(byteArrayOf(10, 1, 2, 3), 31).isEmpty())
    }

    @Test fun `text field only accepts characters supported by legacy adb text input`() {
        assertTrue(supportedTvText("Hello 123"))
        assertFalse(supportedTvText("中文"))
        assertFalse(supportedTvText(""))
        assertFalse(supportedTvText("  "))
        assertFalse(supportedTvText("a\nreboot"))
        assertFalse(supportedTvText("abc; reboot"))
        assertFalse(supportedTvText("a".repeat(1025)))
    }
}
