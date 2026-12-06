package app.tela

import app.tela.feature.cast.PreviewBufferProbe
import app.tela.feature.cast.PreviewSurfaceOwnership
import app.tela.feature.cast.SurfaceAttachment
import org.junit.Assert.*
import org.junit.Test

class PreviewSurfaceOwnershipTest {
    @Test fun `allocating a renderer does not attach or start a surface`() {
        val owner = PreviewSurfaceOwnership<Any>()
        assertEquals(1L, owner.newRenderer())
        assertNull(owner.surface)
        assertEquals(0L, owner.revision)
    }

    @Test fun `same renderer and native surface preserve their lease across recomposition`() {
        val owner = PreviewSurfaceOwnership<Any>()
        val renderer = owner.newRenderer()
        val surface = Any()
        assertEquals(SurfaceAttachment.CHANGED, owner.attach(renderer, surface))
        val revision = owner.revision
        repeat(10) { assertEquals(SurfaceAttachment.SAME, owner.attach(renderer, surface)) }
        assertEquals(revision, owner.revision)
        assertSame(surface, owner.surface)
    }

    @Test fun `a truly replaced native surface requires recovery but stale destruction is ignored`() {
        val owner = PreviewSurfaceOwnership<Any>()
        val renderer = owner.newRenderer()
        val first = Any()
        val second = Any()
        owner.attach(renderer, first)
        assertEquals(SurfaceAttachment.CHANGED, owner.attach(renderer, second))
        assertFalse(owner.detach(renderer, first))
        assertSame(second, owner.surface)
        assertTrue(owner.owns(renderer, second))
    }

    @Test fun `old renderer cannot attach detach or release the new renderer surface`() {
        val owner = PreviewSurfaceOwnership<Any>()
        val old = owner.newRenderer()
        val first = Any()
        owner.attach(old, first)
        val current = owner.newRenderer()
        val second = Any()
        owner.attach(current, second)
        assertEquals(SurfaceAttachment.IGNORED, owner.attach(old, first))
        assertFalse(owner.detach(old, first))
        assertFalse(owner.release(old))
        assertTrue(owner.owns(current, second))
    }

    @Test fun `a renderer replacement is distinct even when the Java surface wrapper is reused`() {
        val owner = PreviewSurfaceOwnership<Any>()
        val surface = Any()
        val old = owner.newRenderer()
        owner.attach(old, surface)
        val current = owner.newRenderer()
        assertEquals(SurfaceAttachment.CHANGED, owner.attach(current, surface))
        assertFalse(owner.detach(old, surface))
        assertTrue(owner.owns(current, surface))
    }

    @Test fun `released renderer is terminal and a fresh renderer can attach`() {
        val owner = PreviewSurfaceOwnership<Any>()
        val old = owner.newRenderer()
        val surface = Any()
        owner.attach(old, surface)
        assertTrue(owner.release(old))
        assertFalse(owner.release(old))
        assertNull(owner.surface)
        assertEquals(SurfaceAttachment.IGNORED, owner.attach(old, surface))
        val current = owner.newRenderer()
        assertEquals(SurfaceAttachment.CHANGED, owner.attach(current, surface))
    }

    @Test fun `releasing an uncommitted newer renderer does not invalidate the visible renderer`() {
        val owner = PreviewSurfaceOwnership<Any>()
        val visible = owner.newRenderer()
        val surface = Any()
        owner.attach(visible, surface)
        val discarded = owner.newRenderer()
        assertFalse(owner.release(discarded))
        assertTrue(owner.owns(visible, surface))
        assertEquals(SurfaceAttachment.SAME, owner.attach(visible, surface))
        assertEquals(SurfaceAttachment.IGNORED, owner.attach(discarded, Any()))
    }

    @Test fun `closing the view model prevents every late surface from starting a new session`() {
        val owner = PreviewSurfaceOwnership<Any>()
        val renderer = owner.newRenderer()
        val surface = Any()
        owner.attach(renderer, surface)
        owner.close()
        assertNull(owner.surface)
        assertFalse(owner.owns(renderer, surface))
        assertFalse(owner.detach(renderer, surface))
        assertEquals(SurfaceAttachment.IGNORED, owner.attach(renderer, surface))
        assertEquals(SurfaceAttachment.IGNORED, owner.attach(owner.newRenderer(), Any()))
    }

    @Test fun `resize keeps the same native surface and duplicate size callbacks do not probe again`() {
        val owner = PreviewSurfaceOwnership<Any>()
        val renderer = owner.newRenderer()
        val surface = Any()
        owner.attach(renderer, surface)
        assertNotNull(owner.resized(renderer, surface, 640, 360))
        assertNull(owner.resized(renderer, surface, 640, 360))
        assertNull(owner.resized(renderer, surface, 0, 360))
        assertSame(surface, owner.surface)
        assertTrue(owner.owns(renderer, surface))
    }

    @Test fun `only the newest actual resize can recover a missing static picture buffer`() {
        val owner = PreviewSurfaceOwnership<Any>()
        val renderer = owner.newRenderer()
        val surface = Any()
        owner.attach(renderer, surface)
        val old = owner.resized(renderer, surface, 640, 360)!!
        val current = owner.resized(renderer, surface, 1280, 720)!!
        assertFalse(owner.claimEmptyBufferRecovery(renderer, surface, old))
        assertTrue(owner.claimEmptyBufferRecovery(renderer, surface, current))
    }

    @Test fun `proven empty buffer permits at most one fallback per resize`() {
        val owner = PreviewSurfaceOwnership<Any>()
        val renderer = owner.newRenderer()
        val surface = Any()
        owner.attach(renderer, surface)
        assertFalse(owner.claimEmptyBufferRecovery(renderer, surface, owner.revision))
        val first = owner.resized(renderer, surface, 640, 360)!!
        assertTrue(owner.claimEmptyBufferRecovery(renderer, surface, first))
        assertFalse(owner.claimEmptyBufferRecovery(renderer, surface, first))
        val second = owner.resized(renderer, surface, 1280, 720)!!
        assertTrue(owner.claimEmptyBufferRecovery(renderer, surface, second))
        assertFalse(owner.claimEmptyBufferRecovery(renderer, surface, second))
    }

    @Test fun `destruction and recreation invalidate probes even with the same surface object`() {
        val owner = PreviewSurfaceOwnership<Any>()
        val renderer = owner.newRenderer()
        val surface = Any()
        owner.attach(renderer, surface)
        val old = owner.resized(renderer, surface, 640, 360)!!
        assertTrue(owner.detach(renderer, surface))
        owner.attach(renderer, surface)
        assertFalse(owner.claimEmptyBufferRecovery(renderer, surface, old))
        assertNull(owner.resized(renderer - 1, surface, 1280, 720))
    }

    @Test fun `a delayed buffer result cannot restart a newer capture on the same native surface`() {
        val owner = PreviewSurfaceOwnership<Any>()
        val renderer = owner.newRenderer()
        val surface = Any()
        owner.attach(renderer, surface)
        val revision = owner.resized(renderer, surface, 640, 360)!!
        val oldCapture = PreviewBufferProbe(revision, 1L)
        assertTrue(oldCapture.isCurrent(owner.revision, 1L))
        assertFalse(oldCapture.isCurrent(owner.revision, 2L))
        owner.resized(renderer, surface, 1280, 720)
        assertFalse(oldCapture.isCurrent(owner.revision, 1L))
    }
}
