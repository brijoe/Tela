package app.tela

import app.tela.core.model.AppIconSpec
import app.tela.core.model.TvDevice
import app.tela.feature.devices.deviceModelSubtitle
import org.junit.Assert.*
import org.junit.Test

class PresentationAndIconTest {
    @Test fun `device without alias does not repeat model`() {
        val device = TvDevice("sample", "MiTV", "192.168.1.2")
        assertNull(deviceModelSubtitle(device))
        assertNull(deviceModelSubtitle(device.copy(alias = "mitv")))
    }
    @Test fun `device alias preserves distinct model information`() {
        val device = TvDevice("sample", "MiTV", "192.168.1.2", alias = "客厅电视")
        assertEquals("MiTV", deviceModelSubtitle(device))
    }
    @Test fun `high resolution cache never reuses legacy icon filename`() {
        assertEquals(256, AppIconSpec.PIXELS)
        assertEquals("tv.example.app-7-12345-256px.png", AppIconSpec.cacheName("tv.example.app", 7, 12345))
        assertNotEquals("tv.example.app-7-12345.png", AppIconSpec.cacheName("tv.example.app", 7, 12345))
        assertNotEquals(AppIconSpec.cacheName("tv.example.app", 7, 12345), AppIconSpec.cacheName("tv.example.app", 8, 12345))
    }
    @Test fun `invalid icon cache arguments are rejected`() {
        assertTrue(runCatching { AppIconSpec.cacheName("../escape", 1, 1) }.isFailure)
        assertTrue(runCatching { AppIconSpec.cacheName("tv.example", -1, 1) }.isFailure)
    }
}
