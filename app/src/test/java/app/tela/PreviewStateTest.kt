package app.tela

import app.tela.core.model.CastQuality
import app.tela.feature.cast.CastUi
import app.tela.feature.cast.PreviewPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewStateTest {
    @Test
    fun `preview is off and not requested by default`() {
        val state = CastUi()
        assertEquals(PreviewPhase.OFF, state.phase)
        assertFalse(state.requested)
        assertFalse(state.casting)
        assertEquals(null, state.error)
    }

    @Test
    fun `only a first frame marked live counts as casting`() {
        assertTrue(CastUi(PreviewPhase.STARTING).requested)
        assertFalse(CastUi(PreviewPhase.STARTING).casting)
        assertTrue(CastUi(PreviewPhase.LIVE).requested)
        assertTrue(CastUi(PreviewPhase.LIVE).casting)
        assertFalse(CastUi(PreviewPhase.INTERRUPTED).requested)
        assertFalse(CastUi(PreviewPhase.INTERRUPTED).casting)
    }

    @Test
    fun `surface detach preserves requested preview but requires a new first frame`() {
        val live = CastUi(PreviewPhase.LIVE, quality = CastQuality.P1080)
        val detached = live.detached()
        assertEquals(PreviewPhase.STARTING, detached.phase)
        assertTrue(detached.requested)
        assertFalse(detached.casting)
        assertEquals(CastQuality.P1080, detached.quality)
    }

    @Test
    fun `genuine surface recovery is visible without pretending the new window is live`() {
        val recovery = CastUi(PreviewPhase.LIVE, quality = CastQuality.P1080).detached(recoveringSurface = true)
        assertEquals(PreviewPhase.STARTING, recovery.phase)
        assertTrue(recovery.recoveringSurface)
        assertTrue(recovery.requested)
        assertFalse(recovery.casting)
        assertEquals(CastQuality.P1080, recovery.quality)
    }

    @Test
    fun `late recovery signals cannot enable a stopped or failed preview`() {
        val off = CastUi()
        val failed = CastUi(PreviewPhase.INTERRUPTED, "stream stopped")
        assertEquals(off, off.detached(recoveringSurface = true))
        assertEquals(failed, failed.detached(recoveringSurface = true))
        assertFalse(off.detached(recoveringSurface = true).requested)
        assertFalse(failed.detached(recoveringSurface = true).requested)
    }

    @Test
    fun `surface migration does not enable an off or failed preview`() {
        val off = CastUi()
        val failed = CastUi(PreviewPhase.INTERRUPTED, "transport lost", CastQuality.P720)
        assertEquals(off, off.detached())
        assertEquals(failed, failed.detached())
        assertFalse(failed.detached().requested)
    }
}
