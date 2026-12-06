package app.tela

import app.tela.feature.remote.RemoteFullscreenState
import org.junit.Assert.*
import org.junit.Test

class RemoteFullscreenStateTest {
    private val initial = RemoteFullscreenState()

    @Test fun `initial state does not request orientation or claim fullscreen`() {
        assertFalse(initial.active)
        assertFalse(initial.hasEntered)
        assertNull(initial.requestedPortrait)
        assertEquals(listOf(false, true, false), initial.save())
    }

    @Test fun `portrait entry explicitly starts landscape and captures portrait return`() {
        val entered = initial.enter(currentPortrait = true)
        assertTrue(entered.active)
        assertTrue(entered.hasEntered)
        assertTrue(entered.returnPortrait)
        assertEquals(false, entered.requestedPortrait)
    }

    @Test fun `exit clears active and restores actual portrait source`() {
        val exited = initial.enter(currentPortrait = true).exit()
        assertFalse(exited.active)
        assertTrue(exited.hasEntered)
        assertTrue(exited.returnPortrait)
        assertEquals(true, exited.requestedPortrait)
    }

    @Test fun `landscape source remains landscape after exiting fullscreen`() {
        val entered = initial.enter(currentPortrait = false)
        assertTrue(entered.active)
        assertEquals(false, entered.requestedPortrait)
        val exited = entered.exit()
        assertFalse(exited.active)
        assertFalse(exited.returnPortrait)
        assertEquals(false, exited.requestedPortrait)
    }

    @Test fun `each later entry captures its new actual source direction`() {
        val first = initial.enter(currentPortrait = true).exit()
        val second = first.enter(currentPortrait = false)
        assertTrue(second.active)
        assertFalse(second.returnPortrait)
        assertEquals(false, second.exit().requestedPortrait)
        val third = second.exit().enter(currentPortrait = true)
        assertTrue(third.returnPortrait)
        assertEquals(false, third.requestedPortrait)
        assertEquals(true, third.exit().requestedPortrait)
    }

    @Test fun `repeated exit is a no-op and never creates an initial orientation request`() {
        assertSame(initial, initial.exit())
        assertNull(initial.exit().requestedPortrait)
        for (sourcePortrait in listOf(false, true)) {
            val exited = initial.enter(sourcePortrait).exit()
            assertSame(exited, exited.exit())
            assertFalse(exited.exit().active)
            assertEquals(sourcePortrait, exited.exit().requestedPortrait)
        }
    }

    @Test fun `saved fullscreen records preserve the captured return direction`() {
        for (sourcePortrait in listOf(false, true)) {
            val entered = initial.enter(sourcePortrait)
            val restored = RemoteFullscreenState.restore(entered.save())
            assertEquals(entered, restored)
            assertTrue(restored.active)
            assertEquals(false, restored.requestedPortrait)
            assertEquals(sourcePortrait, restored.exit().requestedPortrait)
        }
    }

    @Test fun `saved exited records retain return direction without becoming fullscreen again`() {
        for (sourcePortrait in listOf(false, true)) {
            val exited = initial.enter(sourcePortrait).exit()
            val restored = RemoteFullscreenState.restore(exited.save())
            assertEquals(exited, restored)
            assertFalse(restored.active)
            assertEquals(sourcePortrait, restored.requestedPortrait)
        }
        assertEquals(initial, RemoteFullscreenState.restore(initial.save()))
        assertNull(RemoteFullscreenState.restore(initial.save()).requestedPortrait)
    }

    @Test fun `unknown lengths including previous four-field records safely restore default`() {
        for (size in 0..8) {
            if (size != 3) assertEquals(initial, RemoteFullscreenState.restore(List(size) { true }))
        }
        assertEquals(initial, RemoteFullscreenState.restore(listOf(true, false, true, true)))
    }

    @Test fun `never-entered records cannot claim active or a nondefault return direction`() {
        for (record in listOf(
            listOf(true, true, false),
            listOf(true, false, false),
            listOf(false, false, false),
        )) assertEquals(initial, RemoteFullscreenState.restore(record))
    }

    @Suppress("UNCHECKED_CAST")
    @Test fun `unchecked platform elements cannot crash restore`() {
        for (record in listOf(
            listOf(true, true, 1),
            listOf(true, null, true),
            listOf("true", false, true),
        )) assertEquals(initial, RemoteFullscreenState.restore(record as List<Boolean>))
    }
}
