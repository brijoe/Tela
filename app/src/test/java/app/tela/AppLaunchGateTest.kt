package app.tela

import app.tela.feature.apps.AppLaunchGate
import app.tela.feature.apps.AppLaunchToken
import org.junit.Assert.*
import org.junit.Test

class AppLaunchGateTest {
    @Test fun `an unbound view model cannot start a launch`() {
        assertNull(AppLaunchGate().begin("tv-a:1", "app.one"))
    }

    @Test fun `duplicate and different apps cannot queue behind an in-flight launch`() {
        val gate = AppLaunchGate()
        gate.bind("tv-a:1")
        val first = checkNotNull(gate.begin("tv-a:1", "app.one"))
        assertNull(gate.begin("tv-a:1", "app.one"))
        assertNull(gate.begin("tv-a:1", "app.two"))
        assertTrue(gate.owns(first))
    }

    @Test fun `completion or failure release admits an explicit retry`() {
        val gate = AppLaunchGate()
        gate.bind("tv-a:1")
        val first = checkNotNull(gate.begin("tv-a:1", "app.one"))
        assertTrue(gate.finish(first))
        val retry = checkNotNull(gate.begin("tv-a:1", "app.one"))
        assertNotEquals(first.id, retry.id)
        assertTrue(gate.owns(retry))
    }

    @Test fun `late finally from an old TV cannot clear the new TV launch`() {
        val gate = AppLaunchGate()
        gate.bind("tv-a:1")
        val old = checkNotNull(gate.begin("tv-a:1", "app.one"))
        gate.bind("tv-b:2")
        val current = checkNotNull(gate.begin("tv-b:2", "app.two"))
        assertFalse(gate.owns(old))
        assertFalse(gate.finish(old))
        assertTrue(gate.owns(current))
    }

    @Test fun `stale tap cannot rebind the gate to the old session`() {
        val gate = AppLaunchGate()
        gate.bind("tv-b:2")
        assertNull(gate.begin("tv-a:1", "app.one"))
        assertNotNull(gate.begin("tv-b:2", "app.two"))
    }

    @Test fun `catalog refresh on the same binding does not release the launch`() {
        val gate = AppLaunchGate()
        gate.bind("tv-a:1")
        val current = checkNotNull(gate.begin("tv-a:1", "app.one"))
        gate.bind("tv-a:1")
        assertTrue(gate.owns(current))
        assertNull(gate.begin("tv-a:1", "app.two"))
    }

    @Test fun `revisiting an old binding still rejects that binding old token`() {
        val gate = AppLaunchGate()
        gate.bind("tv-a:1")
        val old = checkNotNull(gate.begin("tv-a:1", "app.one"))
        gate.bind(null)
        gate.bind("tv-a:1")
        val current = checkNotNull(gate.begin("tv-a:1", "app.one"))
        assertFalse(gate.finish(old))
        assertTrue(gate.owns(current))
    }

    @Test fun `view model clear invalidates pending completion and cannot be revived`() {
        val gate = AppLaunchGate()
        gate.bind("tv-a:1")
        val old = checkNotNull(gate.begin("tv-a:1", "app.one"))
        gate.clear()
        gate.bind("tv-b:2")
        assertFalse(gate.owns(old))
        assertFalse(gate.finish(old))
        assertNull(gate.begin("tv-b:2", "app.two"))
    }

    @Test fun `same-field token from another owner cannot finish a request`() {
        val gate = AppLaunchGate()
        gate.bind("tv-a:1")
        val current = checkNotNull(gate.begin("tv-a:1", "app.one"))
        val copied = AppLaunchToken(current.id, current.bindingKey, current.packageName)
        assertFalse(gate.finish(copied))
        assertTrue(gate.owns(current))
    }

    @Test fun `repeated finally does not release a later request on the same TV`() {
        val gate = AppLaunchGate()
        gate.bind("tv-a:1")
        val old = checkNotNull(gate.begin("tv-a:1", "app.one"))
        assertTrue(gate.finish(old))
        val current = checkNotNull(gate.begin("tv-a:1", "app.two"))
        assertFalse(gate.finish(old))
        assertTrue(gate.owns(current))
    }
}
