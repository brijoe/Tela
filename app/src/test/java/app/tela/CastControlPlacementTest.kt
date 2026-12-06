package app.tela

import app.tela.feature.cast.CastControlPlacement
import app.tela.feature.cast.castControlPlacement
import app.tela.feature.remote.remoteLayout
import org.junit.Assert.*
import org.junit.Test

class CastControlPlacementTest {
    private fun assertBounded(width: Float, placement: CastControlPlacement) {
        assertEquals(4, placement.slots.size)
        placement.slots.forEach { slot ->
            assertTrue("negative x: $slot", slot.x >= -.1f)
            assertTrue("negative y: $slot", slot.y >= -.1f)
            assertTrue(slot.width >= 0f && slot.height > 0f)
            assertTrue("horizontal overflow: $slot", slot.x + slot.width <= width + .2f)
            assertTrue("vertical overflow: $slot", slot.y + slot.height <= placement.contentHeight + .2f)
        }
    }

    @Test fun `portrait uses one fixed ordered set of preview and control slots`() {
        for ((width, height) in listOf(375f to 644f, 360f to 572f, 412f to 747f, 320f to 480f)) {
            for (preview in listOf(false, true)) {
                val layout = remoteLayout(width, height, preview)
                val placement = castControlPlacement(width, height, layout, preview)
                assertBounded(width, placement)
                assertEquals(0f, placement.preview.y, .01f)
                assertTrue(placement.pad.y >= placement.preview.height)
                assertTrue(placement.navigation.y >= placement.pad.y + placement.pad.height)
                assertTrue(placement.utility.y >= placement.navigation.y + placement.navigation.height)
            }
        }
    }

    @Test fun `landscape active picture stays in the first slot while controls move to the right`() {
        val layout = remoteLayout(812f, 320f, true)
        val placement = castControlPlacement(812f, 320f, layout, true)
        assertBounded(812f, placement)
        assertTrue(placement.preview.x + placement.preview.width < placement.pad.x)
        assertTrue(placement.preview.x + placement.preview.width < placement.navigation.x)
        assertTrue(placement.preview.height >= layout.previewWidth * 9 / 16 + 48f)
        assertEquals(layout.padDiameter, placement.pad.width, .01f)
    }

    @Test fun `landscape disabled picture uses a right-hand enable slot and a left-hand pad`() {
        val layout = remoteLayout(812f, 320f, false)
        val placement = castControlPlacement(812f, 320f, layout, false)
        assertBounded(812f, placement)
        assertTrue(placement.pad.x + placement.pad.width < placement.preview.x)
        assertEquals(52f, placement.preview.height, .01f)
        assertEquals(placement.preview.x, placement.navigation.x, .01f)
    }

    @Test fun `short landscape gives every control its real height and scrolls instead of squeezing it`() {
        val layout = remoteLayout(812f, 220f, false, 2f)
        val placement = castControlPlacement(812f, 220f, layout, false, 2f)
        assertBounded(812f, placement)
        assertTrue(placement.scroll)
        assertTrue(placement.contentHeight > 220f)
        assertTrue(placement.navigation.height >= 48f)
        assertTrue(placement.utility.height >= layout.utilityRowHeight * 2 + 6f)
    }

    @Test fun `short portrait fullscreen retains a nonzero preview slot and scrollable controls`() {
        val layout = remoteLayout(360f, 420f, true, fullscreen = true)
        val placement = castControlPlacement(360f, 420f, layout, true)
        assertBounded(360f, placement)
        assertTrue(placement.scroll)
        assertTrue(placement.preview.height >= layout.previewWidth * 9 / 16 + 48f)
        assertTrue(placement.pad.height >= 168f)
    }

    @Test fun `font scale changes geometry without changing slot order or count`() {
        for (scale in listOf(1f, 1.7f, 2f)) {
            val layout = remoteLayout(375f, 644f, true, scale)
            val placement = castControlPlacement(375f, 644f, layout, true, scale)
            assertBounded(375f, placement)
            assertEquals(placement.preview, placement.slots[0])
            assertEquals(placement.pad, placement.slots[1])
            assertEquals(placement.navigation, placement.slots[2])
            assertEquals(placement.utility, placement.slots[3])
        }
    }

    @Test fun `zero bounds are rejected before constructing placement constraints`() {
        val layout = remoteLayout(375f, 644f, false)
        assertThrows(IllegalArgumentException::class.java) { castControlPlacement(0f, 644f, layout, false) }
        assertThrows(IllegalArgumentException::class.java) { castControlPlacement(375f, 0f, layout, false) }
        assertThrows(IllegalArgumentException::class.java) { castControlPlacement(375f, 644f, layout, false, 0f) }
    }
}
