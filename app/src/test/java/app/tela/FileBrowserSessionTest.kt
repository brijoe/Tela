package app.tela

import app.tela.feature.files.FileBrowserSession
import org.junit.Assert.*
import org.junit.Test

class FileBrowserSessionTest {
    @Test fun `restoring cached directory skips initial roots and list request`() {
        val restored = FileBrowserSession(restoredFromMemory = true)
        repeat(5) { assertFalse(restored.beginInitialRead()) }
        restored.interruptedBeforeResult(true)
        assertFalse(restored.beginInitialRead())
    }
    @Test fun `same TV session schedules only one initial directory read`() {
        val session = FileBrowserSession()
        assertTrue(session.beginInitialRead())
        repeat(10) { assertFalse(session.beginInitialRead()) }
    }
    @Test fun `returning with cached contents never refreshes`() {
        val session = FileBrowserSession()
        assertTrue(session.beginInitialRead())
        session.interruptedBeforeResult(true)
        assertFalse(session.beginInitialRead())
    }
    @Test fun `read failure waits for manual retry instead of auto polling`() {
        val session = FileBrowserSession()
        session.beginInitialRead()
        session.interruptedBeforeResult(true)
        repeat(3) { assertFalse(session.beginInitialRead()) }
    }
    @Test fun `leaving before any result allows initial read to resume next visit`() {
        val session = FileBrowserSession()
        session.beginInitialRead()
        session.interruptedBeforeResult(false)
        assertTrue(session.beginInitialRead())
    }
    @Test fun `new device session does not reuse previous read gate`() {
        val old = FileBrowserSession()
        old.beginInitialRead()
        val next = FileBrowserSession()
        assertTrue(next.beginInitialRead())
    }
}
