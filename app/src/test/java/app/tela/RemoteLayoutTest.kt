package app.tela

import app.tela.feature.remote.remoteLayout
import app.tela.feature.remote.remoteUtilityCompact
import org.junit.Assert.*
import org.junit.Test

class RemoteLayoutTest {
    @Test fun `portrait uses available body without reserved empty picture area`() {
        for ((width, height) in listOf(375f to 644f, 360f to 572f, 412f to 747f, 320f to 480f)) {
            val layout = remoteLayout(width, height, false)
            assertFalse(layout.landscape)
            assertTrue(layout.fits)
            assertEquals(52f, layout.previewHeight, .1f)
            assertEquals(height, layout.previewHeight + layout.controlsHeight, .1f)
            assertTrue(layout.padDiameter <= width - 36f)
            assertTrue(layout.padDiameter * .28f >= 47f)
        }
    }

    @Test fun `enabled preview fits 16 by 9 with footer while retaining all controls`() {
        for ((width, height) in listOf(375f to 644f, 360f to 572f, 412f to 747f)) {
            val layout = remoteLayout(width, height, true)
            assertTrue(layout.inlineAvailable)
            assertTrue(layout.fits)
            assertEquals(layout.previewWidth * 9 / 16 + 60f, layout.previewHeight, .2f)
            assertEquals(height, layout.previewHeight + layout.controlsHeight, .2f)
            val utilityHeight = if (remoteUtilityCompact(width - 36f)) layout.utilityRowHeight * 2 + 6 else layout.utilityRowHeight
            assertTrue(layout.controlsHeight >= layout.padDiameter + layout.navigationHeight + utilityHeight + 55f)
        }
    }

    @Test fun `closed preview expands pad instead of retaining picture placeholder`() {
        val off = remoteLayout(375f, 644f, false)
        val on = remoteLayout(375f, 644f, true)
        assertTrue(off.padDiameter > on.padDiameter)
        assertTrue(off.previewHeight < on.previewHeight)
    }

    @Test fun `short window offers landscape picture without crushing buttons`() {
        val layout = remoteLayout(360f, 420f, true)
        assertFalse(layout.inlineAvailable)
        assertEquals(0f, layout.previewWidth, .1f)
        assertTrue(layout.fits)
        assertTrue(layout.padDiameter >= 168f)
    }

    @Test fun `landscape video and independent controls both fit body height`() {
        for (width in listOf(600f, 750f, 915f)) {
            val layout = remoteLayout(width, 330f, true)
            assertTrue(layout.landscape)
            assertTrue(layout.fits)
            assertTrue(layout.previewHeight <= 330f)
            assertTrue(layout.previewWidth + layout.controlWidth + 48 <= width + .1f)
            assertTrue(layout.padDiameter + layout.navigationHeight + layout.utilityRowHeight + 24 <= 330f)
        }
    }

    @Test fun `landscape pure remote puts pad beside controls without an empty picture box`() {
        val layout = remoteLayout(812f, 320f, false)
        assertTrue(layout.landscape)
        assertTrue(layout.fits)
        assertTrue(layout.padDiameter >= 240f)
    }

    @Test fun `font scaling consumes measured height instead of hiding overflow`() {
        val normal = remoteLayout(375f, 644f, true, 1f)
        val large = remoteLayout(375f, 644f, true, 1.7f)
        assertTrue(large.fits)
        assertTrue(large.navigationHeight > normal.navigationHeight)
        assertTrue(large.utilityRowHeight > normal.utilityRowHeight)
    }

    @Test fun `very short accessibility window explicitly uses overflow fallback`() {
        val layout = remoteLayout(320f, 250f, true, 2f)
        assertFalse(layout.fits)
        assertTrue(layout.previewHeight + layout.controlsHeight > 250f)
        assertTrue(layout.navigationHeight >= 48f)
    }

    @Test fun `lower volume controls keep at least forty eight dp targets`() {
        for (width in listOf(228f, 264f, 280f, 284f, 339f, 376f)) {
            if (remoteUtilityCompact(width)) assertTrue(width / 3 >= 48f)
            else assertTrue((width - 60f * 2 - 8f * 2) / 3 >= 48f)
        }
    }

    @Test fun `invalid bounds do not create unsafe layouts`() {
        assertTrue(runCatching { remoteLayout(0f, 600f, true) }.isFailure)
        assertTrue(runCatching { remoteLayout(375f, 0f, true) }.isFailure)
        assertTrue(runCatching { remoteLayout(375f, 600f, true, 0f) }.isFailure)
    }
}
