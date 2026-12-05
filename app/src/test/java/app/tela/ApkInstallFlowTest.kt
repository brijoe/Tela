package app.tela

import app.tela.core.data.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ApkInstallFlowTest {
    @Test fun `prepared package has no installation side effect before confirmation`() {
        val gate = ApkConfirmationGate<String>()
        var writes = 0
        gate.stage("tv-a:1", "prepared.apk")
        assertEquals(0, writes)
        val confirmed = gate.confirm("tv-a:1")
        if (confirmed != null) writes++
        assertEquals("prepared.apk", confirmed)
        assertEquals(1, writes)
        assertNull(gate.confirm("tv-a:1"))
    }

    @Test fun `cancelling confirmation returns prepared file without installation`() {
        val gate = ApkConfirmationGate<String>()
        gate.stage("tv-a:1", "prepared.apk")
        assertEquals("prepared.apk", gate.discard())
        assertNull(gate.confirm("tv-a:1"))
    }

    @Test fun `different TV or connection generation never confirms previous selection`() {
        for (key in listOf("tv-b:1", "tv-a:2")) {
            val gate = ApkConfirmationGate<String>()
            gate.stage("tv-a:1", "prepared.apk")
            assertNull(gate.confirm(key))
        }
    }

    @Test fun `package parsing is not installation and connecting is not success`() {
        val pending = ApkInstallState(ApkInstallPhase.AWAITING_CONFIRMATION)
        assertTrue(pending.busy)
        assertFalse(pending.terminal)
        assertFalse(ApkInstallState(ApkInstallPhase.CONNECTING).terminal)
        assertTrue(ApkInstallState(ApkInstallPhase.RESULT_UNKNOWN).terminal)
        assertFalse(ApkInstallState(ApkInstallPhase.RESULT_UNKNOWN).busy)
    }

    @Test fun `only explicit package manager success is accepted`() {
        assertEquals(ApkPmResult.SUCCESS, parseApkPmResult(0, "Performing Streamed Install\nSuccess\n"))
        assertEquals(ApkPmResult.FAILURE, parseApkPmResult(0, "Failure [INSTALL_FAILED_VERSION_DOWNGRADE]"))
        assertEquals(ApkPmResult.FAILURE, parseApkPmResult(1, "Success"))
        assertEquals(ApkPmResult.UNKNOWN, parseApkPmResult(0, ""))
        assertEquals(ApkPmResult.UNKNOWN, parseApkPmResult(0, "Success-ish"))
    }

    @Test(timeout = 5000) fun `total deadline actively closes a blocking operation`() = runBlocking {
        val gate = CountDownLatch(1)
        val closes = AtomicInteger()
        val failure = runCatching {
            withContext(Dispatchers.IO) {
                ApkBlockingDeadline().run(80, { closes.incrementAndGet(); gate.countDown() }) {
                    check(gate.await(2, TimeUnit.SECONDS))
                    "not a valid successful result after timeout"
                }
            }
        }.exceptionOrNull()
        assertTrue(failure is ApkDeadlineExceeded)
        assertEquals(1, closes.get())
    }

    @Test(timeout = 5000) fun `cancellation actively closes blocking IO rather than merely cancelling wrapper`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val released = CountDownLatch(1)
        val closed = AtomicInteger()
        val child = launch(Dispatchers.IO) {
            ApkBlockingDeadline().run(60_000, { closed.incrementAndGet(); released.countDown() }) {
                entered.complete(Unit)
                check(released.await(2, TimeUnit.SECONDS))
                Unit
            }
        }
        entered.await()
        child.cancelAndJoin()
        assertTrue(child.isCancelled)
        assertEquals(1, closed.get())
    }

    @Test(timeout = 5000) fun `successful short operation never triggers later deadline close`() = runBlocking {
        val closed = AtomicInteger()
        assertEquals("ok", ApkBlockingDeadline().run(80, { closed.incrementAndGet() }) { "ok" })
        delay(150)
        assertEquals(0, closed.get())
    }
}
