package app.tela

import app.tela.core.adb.TvBinding
import app.tela.core.data.DeviceBusyException
import app.tela.core.data.DeviceTaskRegistry
import app.tela.core.data.DeviceTaskStatus
import app.tela.core.model.TvDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class DeviceTaskRegistryTest {
    private val binding = TvBinding(1, TvDevice("tv-one", "Living room", "192.168.1.20"))

    private suspend fun busy(block: suspend () -> Unit) {
        var rejected = false
        try { block() }
        catch (_: DeviceBusyException) { rejected = true }
        assertTrue("Expected a busy rejection rather than waiting or executing", rejected)
    }

    @Test
    fun `running task blocks switching until its cleanup finishes`() = runBlocking {
        withTimeout(5_000) {
            val registry = DeviceTaskRegistry { true }
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val task = launch { registry.run(binding, "transfer") { started.complete(Unit); release.await() } }
            started.await()
            var switched = false
            busy { registry.switching { switched = true } }
            assertFalse(switched)
            release.complete(Unit)
            task.join()
            registry.switching { switched = true }
            assertTrue(switched)
            assertEquals(DeviceTaskStatus.SUCCEEDED, registry.tasks.value.single().status)
        }
        Unit
    }

    @Test
    fun `cancel task does not cancel caller scope or sibling task`() = runBlocking {
        withTimeout(5_000) {
            val registry = DeviceTaskRegistry { true }
            val firstStarted = CompletableDeferred<Unit>()
            val siblingStarted = CompletableDeferred<Unit>()
            val releaseSibling = CompletableDeferred<Unit>()
            val callerSurvived = CompletableDeferred<Unit>()
            val first = launch {
                try {
                    registry.run(binding, "first") { firstStarted.complete(Unit); awaitCancellation() }
                } catch (_: CancellationException) {
                    assertTrue("Only the run scope should be cancelled", currentCoroutineContext().isActive)
                    callerSurvived.complete(Unit)
                }
            }
            val sibling = launch {
                registry.run(binding, "sibling") { siblingStarted.complete(Unit); releaseSibling.await() }
            }
            firstStarted.await()
            siblingStarted.await()
            registry.cancel(registry.tasks.value.single { it.label == "first" }.id)
            first.join()
            callerSurvived.await()
            assertTrue(currentCoroutineContext().isActive)
            assertTrue(sibling.isActive)
            assertEquals(DeviceTaskStatus.CANCELLED, registry.tasks.value.single { it.label == "first" }.status)
            assertEquals(DeviceTaskStatus.RUNNING, registry.tasks.value.single { it.label == "sibling" }.status)
            releaseSibling.complete(Unit)
            sibling.join()
            assertEquals(DeviceTaskStatus.SUCCEEDED, registry.tasks.value.single { it.label == "sibling" }.status)
        }
        Unit
    }

    @Test
    fun `switching rejects new tasks and another switch without deadlock`() = runBlocking {
        withTimeout(5_000) {
            val registry = DeviceTaskRegistry { true }
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val switch = launch { registry.switching { entered.complete(Unit); release.await() } }
            entered.await()
            busy { registry.run(binding, "must not run") { fail("Task ran during a switch") } }
            busy { registry.switching { fail("A second switch ran concurrently") } }
            busy { registry.cancelAndAwait() }
            assertTrue(registry.tasks.value.isEmpty())
            release.complete(Unit)
            switch.join()
            assertEquals(7, registry.run(binding, "allowed") { 7 })
        }
        Unit
    }

    @Test
    fun `successful and failed tasks retain accurate status and progress`() = runBlocking {
        withTimeout(5_000) {
            val registry = DeviceTaskRegistry { true }
            val result = registry.run(binding, "success") { progress -> progress.update(12, 24); "result" }
            assertEquals("result", result)
            val success = registry.tasks.value.single()
            assertEquals(DeviceTaskStatus.SUCCEEDED, success.status)
            assertEquals(12L, success.bytes)
            assertEquals(24L, success.total)
            assertNull(success.error)
            val failure = IllegalArgumentException("cannot read source")
            try {
                registry.run(binding, "failure") { throw failure }
                fail("Expected original task failure")
            } catch (caught: IllegalArgumentException) {
                // Coroutine stack-trace recovery may clone the Throwable instance.
                assertEquals(failure.javaClass, caught.javaClass)
                assertEquals(failure.message, caught.message)
            }
            val failed = registry.tasks.value.single { it.label == "failure" }
            assertEquals(DeviceTaskStatus.FAILED, failed.status)
            assertEquals("cannot read source", failed.error)
            registry.switching { Unit }
        }
        Unit
    }

    @Test
    fun `cancelAndAwait keeps admission closed until finally cleanup and state removal`() = runBlocking {
        withTimeout(5_000) {
            val registry = DeviceTaskRegistry { true }
            val started = CompletableDeferred<Unit>()
            val cleanupStarted = CompletableDeferred<Unit>()
            val releaseCleanup = CompletableDeferred<Unit>()
            val cleanupDone = CompletableDeferred<Unit>()
            val drained = CompletableDeferred<Unit>()
            val task = launch {
                registry.run(binding, "upload") {
                    try { started.complete(Unit); awaitCancellation() }
                    finally {
                        withContext(NonCancellable) {
                            cleanupStarted.complete(Unit)
                            withTimeout(3_000) { releaseCleanup.await() }
                            cleanupDone.complete(Unit)
                        }
                    }
                }
            }
            started.await()
            val drain = launch { registry.cancelAndAwait(); drained.complete(Unit) }
            cleanupStarted.await()
            assertFalse(drained.isCompleted)
            assertEquals(DeviceTaskStatus.RUNNING, registry.tasks.value.single().status)
            busy { registry.run(binding, "late upload") { Unit } }
            busy { registry.switching { Unit } }
            busy { registry.cancelAndAwait() }
            releaseCleanup.complete(Unit)
            drain.join()
            drained.await()
            task.join()
            assertTrue(cleanupDone.isCompleted)
            assertEquals(DeviceTaskStatus.CANCELLED, registry.tasks.value.single().status)
            registry.switching { Unit }
            assertEquals(9, registry.run(binding, "after drain") { 9 })
        }
        Unit
    }

    @Test
    fun `cancelAndSwitch holds one admission barrier through cleanup and switch`() = runBlocking {
        withTimeout(5_000) {
            val registry = DeviceTaskRegistry { true }
            val taskStarted = CompletableDeferred<Unit>()
            val cleanupStarted = CompletableDeferred<Unit>()
            val releaseCleanup = CompletableDeferred<Unit>()
            val switchStarted = CompletableDeferred<Unit>()
            val releaseSwitch = CompletableDeferred<Unit>()
            val task = launch {
                registry.run(binding, "upload") {
                    try { taskStarted.complete(Unit); awaitCancellation() }
                    finally { withContext(NonCancellable) { cleanupStarted.complete(Unit); withTimeout(3_000) { releaseCleanup.await() } } }
                }
            }
            taskStarted.await()
            val transition = launch {
                registry.cancelAndSwitch {
                    assertEquals(DeviceTaskStatus.CANCELLED, registry.tasks.value.single().status)
                    switchStarted.complete(Unit)
                    releaseSwitch.await()
                }
            }
            cleanupStarted.await()
            busy { registry.run(binding, "during cleanup") { Unit } }
            assertFalse(switchStarted.isCompleted)
            releaseCleanup.complete(Unit)
            switchStarted.await()
            busy { registry.run(binding, "during switch") { Unit } }
            busy { registry.switching { Unit } }
            busy { registry.cancelAndAwait() }
            releaseSwitch.complete(Unit)
            transition.join()
            task.join()
            assertEquals("ready", registry.run(binding, "after switch") { "ready" })
        }
        Unit
    }

    @Test
    fun `cancelling drain caller does not reopen gate before transfer cleanup`() = runBlocking {
        withTimeout(5_000) {
            val registry = DeviceTaskRegistry { true }
            val started = CompletableDeferred<Unit>()
            val cleanupStarted = CompletableDeferred<Unit>()
            val releaseCleanup = CompletableDeferred<Unit>()
            val task = launch {
                registry.run(binding, "upload") {
                    try { started.complete(Unit); awaitCancellation() }
                    finally { withContext(NonCancellable) { cleanupStarted.complete(Unit); withTimeout(3_000) { releaseCleanup.await() } } }
                }
            }
            started.await()
            val drain = launch { registry.cancelAndAwait() }
            cleanupStarted.await()
            drain.cancel()
            busy { registry.run(binding, "still blocked") { Unit } }
            releaseCleanup.complete(Unit)
            drain.join()
            task.join()
            assertTrue(drain.isCancelled)
            registry.switching { Unit }
        }
        Unit
    }

    @Test
    fun `task cannot await its own cancellation`() = runBlocking {
        withTimeout(5_000) {
            val registry = DeviceTaskRegistry { true }
            try {
                registry.run(binding, "self drain") { registry.cancelAndAwait() }
                fail("Expected self-await rejection")
            } catch (failure: IllegalStateException) {
                assertTrue(failure.message.orEmpty().contains("itself"))
            }
            assertEquals(DeviceTaskStatus.FAILED, registry.tasks.value.single().status)
            registry.switching { Unit }
        }
        Unit
    }

    @Test
    fun `different session cannot join running tasks even if external current check races`() = runBlocking {
        withTimeout(5_000) {
            val registry = DeviceTaskRegistry { true }
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val task = launch { registry.run(binding, "first TV") { started.complete(Unit); release.await() } }
            started.await()
            val anotherBinding = binding.copy(generation = 2)
            busy { registry.run(anotherBinding, "second session") { Unit } }
            release.complete(Unit)
            task.join()
            registry.run(anotherBinding, "after previous work") { Unit }
        }
        Unit
    }
}
