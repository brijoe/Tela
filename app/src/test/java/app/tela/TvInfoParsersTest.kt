package app.tela

import app.tela.core.data.TvInfoParsers
import org.junit.Assert.*
import org.junit.Test

class TvInfoParsersTest {
    @Test fun `memory converts kernel kB to bytes and does not estimate missing available`() {
        val memory = TvInfoParsers.memory("MemTotal:       2048000 kB\nMemAvailable:    512000 kB\nMemFree: 3 kB\n")
        assertEquals(2_097_152_000L, memory.totalBytes)
        assertEquals(524_288_000L, memory.availableBytes)
        assertNull(TvInfoParsers.memory("MemTotal: 1024 kB\nMemFree: 128 kB").availableBytes)
    }

    @Test fun `bad memory units overflow and impossible availability are unknown`() {
        assertNull(TvInfoParsers.memory("MemTotal: 1024 MB").totalBytes)
        assertNull(TvInfoParsers.memory("MemTotal: 9223372036854775807 kB").totalBytes)
        assertNull(TvInfoParsers.memory("MemTotal: 10 kB\nMemAvailable: 11 kB").availableBytes)
        assertNull(TvInfoParsers.memory("MemTotal: 0 kB").totalBytes)
    }

    @Test fun `toybox df reads total and available rather than used`() {
        val storage = TvInfoParsers.storage("Filesystem 1K-blocks Used Available Use% Mounted on\n/dev/fuse 1000000 600000 400000 60% /storage/emulated/0\n")!!
        assertEquals(1_024_000_000L, storage.totalBytes)
        assertEquals(409_600_000L, storage.availableBytes)
    }

    @Test fun `df supports a wrapped filesystem name and 512 block headers`() {
        val storage = TvInfoParsers.storage("Filesystem 512-blocks Used Avail Capacity Mounted on\n/very/long/filesystem\n 2000 500 1500 25% /storage/emulated/0\n")!!
        assertEquals(1_024_000L, storage.totalBytes)
        assertEquals(768_000L, storage.availableBytes)
    }

    @Test fun `human df units and invalid capacities are not guessed`() {
        assertNull(TvInfoParsers.storage("Filesystem Size Used Avail Use% Mounted\n/dev/fuse 4G 1G 3G 25% /storage/emulated/0"))
        assertNull(TvInfoParsers.storage("Filesystem 1K-blocks Used Available Use% Mounted\n/dev/fuse 20 1 40 5% /storage/emulated/0"))
        assertNull(TvInfoParsers.storage("df: Permission denied"))
    }

    @Test fun `display selects current main display override not app size or another display`() {
        val display = TvInfoParsers.display("mOverrideDisplayInfo=DisplayInfo{displayId 2, real 640 x 480, refreshRate=30.0}\n" +
            "mBaseDisplayInfo=DisplayInfo{displayId 0, real 3840 x 2160, refreshRate=60.0}\n" +
            "mOverrideDisplayInfo=DisplayInfo{displayId 0, real 1920 x 1080, app 1840 x 1000, refreshRate=59.94}\n")
        assertEquals(1920, display.width)
        assertEquals(1080, display.height)
        assertEquals(59.94, display.refreshHz!!, 0.001)
    }

    @Test fun `Android 9 primary local display without displayId is recognized`() {
        val display = TvInfoParsers.display("mOverrideDisplayInfo=DisplayInfo{uniqueId \"local:0\", app 1920 x 1080, real 1920 x 1080, mode 1, modes [{id=1, width=1920, height=1080, fps=60.000004}]}")
        assertEquals(1920, display.width)
        assertEquals(1080, display.height)
        assertEquals(60.000004, display.refreshHz!!, 0.001)
    }

    @Test fun `refresh comes from active mode not the first supported mode`() {
        val display = TvInfoParsers.display("mBaseDisplayInfo=DisplayInfo{displayId 0, real 1920 x 1080, mode 2, modes [{id=1, width=1920, height=1080, fps=60.0}, {id=2, width=1920, height=1080, fps=50.0}]} ")
        assertEquals(50.0, display.refreshHz!!, 0.001)
    }

    @Test fun `physical size alone is not reported as Android output or panel specification`() {
        val physical = TvInfoParsers.display("Physical size: 3840x2160")
        assertNull(physical.width)
        assertNull(physical.refreshHz)
        val override = TvInfoParsers.display("Physical size: 3840x2160\nOverride size: 1920x1080")
        assertEquals(1920, override.width)
        assertNull(override.refreshHz)
    }

    @Test fun `invalid refresh and absent screen values stay unknown`() {
        val display = TvInfoParsers.display("mBaseDisplayInfo=DisplayInfo{displayId 0, real 0 x 1080, refreshRate=0}")
        assertNull(display.width)
        assertNull(display.height)
        assertNull(display.refreshHz)
        assertNull(TvInfoParsers.display("permission denied").width)
    }

    @Test fun `CPU present ranges count cores without guessing model`() {
        assertEquals(8, TvInfoParsers.cores("0-7\n"))
        assertEquals(6, TvInfoParsers.cores("0-3,6-7"))
        assertEquals(4, TvInfoParsers.cores("0-3,2-3"))
        assertNull(TvInfoParsers.cores("unknown"))
        assertNull(TvInfoParsers.cores("0-99999999"))
        assertNull(TvInfoParsers.cores("7-0"))
    }

    @Test fun `IP list excludes loopback and malformed addresses`() {
        val addresses = TvInfoParsers.ipv4("1: lo inet 127.0.0.1/8\n2: wlan0 inet 192.168.1.50/24\n3: eth0 inet 999.1.1.1/24\n")
        assertEquals(listOf("192.168.1.50"), addresses)
    }

    @Test fun `properties only report provided values without marketing-name inference`() {
        val properties = TvInfoParsers.properties("[ro.product.model]: [MiTV-ANSP0]\n[ro.board.platform]: [jobs]\n[ro.soc.model]: []")
        assertEquals("MiTV-ANSP0", properties["ro.product.model"])
        assertNull(TvInfoParsers.present(properties["ro.soc.model"]))
        assertNull(TvInfoParsers.present("unknown"))
        assertNull(TvInfoParsers.present(null))
    }

    @Test fun `literal network braces require no platform specific regex escaping`() {
        assertEquals("wifi", TvInfoParsers.networkTransport("Active default network: 100\nNetworkAgentInfo{network{100} Transports: WIFI}"))
        assertEquals("ethernet", TvInfoParsers.networkTransport("Active default network: 100\nNetworkAgentInfo{netId=100 Transports: ETHERNET}"))
        assertNull(TvInfoParsers.networkTransport("Active default network: 100\nNetworkAgentInfo{network{1000} Transports: WIFI}"))
    }

    @Test fun `network transport requires an identified active default network`() {
        assertNull(TvInfoParsers.networkTransport("NetworkAgentInfo Transports: WIFI"))
        assertEquals("wifi", TvInfoParsers.networkTransport("Active default network: 101\nNetworkAgentInfo{network{101} Transports: WIFI Capabilities: INTERNET}"))
        assertNull(TvInfoParsers.networkTransport("Active default network: 102\nNetworkAgentInfo{network{101} Transports: WIFI Capabilities: INTERNET}"))
    }
}
