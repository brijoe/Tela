package app.tela

import app.tela.core.adb.TvBinding
import app.tela.core.adb.TvSession
import app.tela.core.adb.TvTransportFactory
import app.tela.core.adb.tvIdentity
import app.tela.core.model.ConnState
import app.tela.core.model.TvDevice
import dadb.AdbShellResponse
import dadb.AdbStream
import dadb.Dadb
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class ControlRecoveryTest {
    private class FakeDadb(
        val marker: String,
        val serial: String = SERIAL_A,
        val model: String = "Test-TV-A",
        val beforeReply: (String) -> Unit = {},
    ) : Dadb {
        val closed = AtomicBoolean(false)
        val closeCalls = AtomicInteger()
        val commands = CopyOnWriteArrayList<String>()

        override fun shell(command: String): AdbShellResponse {
            if (closed.get()) throw IOException("Control socket is closed")
            commands += command
            beforeReply(command)
            if (closed.get()) throw IOException("Control socket closed while reading")
            val output = when (command) {
                "echo tela-ok" -> "tela-ok\n"
                "getprop ro.product.model" -> "$model\n"
                "getprop ro.serialno", "getprop ro.boot.serialno" -> "$serial\n"
                "echo control-marker" -> "$marker\n"
                else -> throw AssertionError("Unexpected diagnostic command: $command")
            }
            return AdbShellResponse(output, "", 0)
        }

        override fun open(destination: String): AdbStream =
            throw AssertionError("This test must use its explicit shell implementation: $destination")

        override fun supportsFeature(feature: String): Boolean = true

        override fun close() {
            closeCalls.incrementAndGet()
            closed.set(true)
        }
    }

    private class FakeTransport : TvTransportFactory {
        private val pending = ConcurrentLinkedQueue<() -> Dadb>()
        val controlCalls = AtomicInteger()
        val authorizationTimeouts = CopyOnWriteArrayList<Int>()
        val readTimeouts = CopyOnWriteArrayList<Pair<Dadb, Int>>()

        fun enqueue(connection: Dadb) { pending.add { connection } }
        fun failNext(message: String) { pending.add { throw IOException(message) } }

        override fun control(device: TvDevice, authorizationTimeoutMs: Int): Dadb {
            controlCalls.incrementAndGet()
            authorizationTimeouts += authorizationTimeoutMs
            return checkNotNull(pending.poll()) { "Recovery unexpectedly requested another socket" }.invoke()
        }

        override fun bound(device: TvDevice, readTimeoutMs: Int): Dadb =
            throw AssertionError("Control recovery must not create a separate bound operation")

        override fun readTimeout(connection: Dadb, timeoutMs: Int) {
            if ((connection as FakeDadb).closed.get()) throw IOException("Socket already closed")
            readTimeouts += connection to timeoutMs
        }
    }

    private data class Fixture(
        val transport: FakeTransport,
        val old: FakeDadb,
        val session: TvSession,
        val binding: TvBinding,
        val state: ConnState.Connected,
    )

    private suspend fun connected(): Fixture {
        val transport = FakeTransport()
        val old = FakeDadb("old-control")
        transport.enqueue(old)
        val clock = AtomicLong(10_000)
        val session = TvSession(transport) { clock.getAndIncrement() }
        val device = TvDevice(
            id = tvIdentity(SERIAL_A, HOST, PORT),
            name = "Saved TV name",
            host = HOST,
            port = PORT,
            alias = "Living room",
        )
        session.connect(device).getOrThrow()
        val state = session.state.value as ConnState.Connected
        assertEquals("Test-TV-A", state.device.name)
        assertEquals("Living room", state.device.alias)
        return Fixture(transport, old, session, session.binding(), state)
    }

    private fun assertPageSessionUnchanged(fixture: Fixture) {
        assertSame("A socket repair must not emit a replacement page state", fixture.state, fixture.session.state.value)
        assertSame(fixture.state.device, fixture.session.device.value)
        assertEquals(fixture.binding.key, fixture.session.binding().key)
        assertEquals("Living room", fixture.session.device.value?.alias)
        assertTrue(fixture.session.matches(fixture.binding))
    }

    @Test(timeout = 8_000)
    fun `page observer never receives transient connection navigation during recovery`() = runBlocking {
        withTimeout(5_000) {
            val fixture = connected()
            val observed = CopyOnWriteArrayList<ConnState>()
            val observer = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
                fixture.session.state.collect { observed += it }
            }
            try {
                fixture.old.close()
                fixture.transport.enqueue(FakeDadb("fresh-control", beforeReply = {
                    assertSame(fixture.state, fixture.session.state.value)
                    assertEquals(fixture.binding.key, fixture.session.binding().key)
                }))
                fixture.session.repairControl(fixture.binding).getOrThrow()
                fixture.transport.failNext("Subsequent recovery unavailable")
                assertTrue(fixture.session.repairControl(fixture.binding).isFailure)
                assertPageSessionUnchanged(fixture)
                assertEquals("No idle, connecting or replacement state may flash to the UI", 1, observed.size)
                assertSame(fixture.state, observed.single())
            } finally {
                observer.cancelAndJoin()
                fixture.session.disconnect()
            }
        }
    }

    @Test(timeout = 8_000)
    fun `dead control is replaced without rebuilding logical session or page state`() = runBlocking {
        withTimeout(5_000) {
            val fixture = connected()
            val replacement = FakeDadb("replacement-control", model = "Must not overwrite cached model")
            try {
                fixture.old.close()
                assertFalse(fixture.session.probe(fixture.binding))
                fixture.transport.enqueue(replacement)

                fixture.session.repairControl(fixture.binding).getOrThrow()

                assertPageSessionUnchanged(fixture)
                assertEquals("Test-TV-A", fixture.session.device.value?.name)
                assertTrue(fixture.old.closed.get())
                assertFalse(replacement.closed.get())
                assertEquals("replacement-control", fixture.session.shellBound(fixture.binding, "echo control-marker").trim())
                assertFalse(fixture.old.commands.contains("echo control-marker"))
                assertTrue(replacement.commands.contains("echo control-marker"))
                assertEquals(listOf(45_000, 5_000), fixture.transport.authorizationTimeouts.toList())
            } finally {
                fixture.session.disconnect()
            }
            assertTrue(replacement.closed.get())
        }
    }

    @Test(timeout = 8_000)
    fun `factory failure preserves binding state and does not close unrelated resources`() = runBlocking {
        withTimeout(5_000) {
            val fixture = connected()
            try {
                fixture.old.close()
                val oldCloseCalls = fixture.old.closeCalls.get()
                fixture.transport.failNext("Recovery dial failed")

                val result = fixture.session.repairControl(fixture.binding)

                assertTrue(result.isFailure)
                assertEquals("Recovery dial failed", result.exceptionOrNull()?.message)
                assertPageSessionUnchanged(fixture)
                assertEquals(oldCloseCalls, fixture.old.closeCalls.get())
                assertEquals(2, fixture.transport.controlCalls.get())
                assertFalse(fixture.session.probe(fixture.binding))
            } finally {
                fixture.session.disconnect()
            }
        }
    }

    @Test(timeout = 8_000)
    fun `candidate shell failure closes only candidate and leaves previous control usable`() = runBlocking {
        withTimeout(5_000) {
            val fixture = connected()
            val replacement = FakeDadb("bad-candidate", beforeReply = { command ->
                if (command == "echo tela-ok") throw IOException("Candidate failed its handshake probe")
            })
            try {
                fixture.transport.enqueue(replacement)

                assertTrue(fixture.session.repairControl(fixture.binding).isFailure)

                assertPageSessionUnchanged(fixture)
                assertTrue(replacement.closed.get())
                assertEquals(1, replacement.closeCalls.get())
                assertFalse(fixture.old.closed.get())
                assertEquals("old-control", fixture.session.shellBound(fixture.binding, "echo control-marker").trim())
            } finally {
                fixture.session.disconnect()
            }
        }
    }

    @Test(timeout = 8_000)
    fun `different TV identity is rejected and candidate cannot replace selected television`() = runBlocking {
        withTimeout(5_000) {
            val fixture = connected()
            val differentTv = FakeDadb("wrong-TV", serial = "test-tv-serial-b")
            try {
                fixture.transport.enqueue(differentTv)

                val result = fixture.session.repairControl(fixture.binding)

                assertTrue(result.isFailure)
                assertPageSessionUnchanged(fixture)
                assertTrue(differentTv.closed.get())
                assertEquals(1, differentTv.closeCalls.get())
                assertFalse(fixture.old.closed.get())
                assertEquals(tvIdentity(SERIAL_A, HOST, PORT), fixture.session.device.value?.id)
                assertEquals("old-control", fixture.session.shellBound(fixture.binding, "echo control-marker").trim())
            } finally {
                fixture.session.disconnect()
            }
        }
    }

    @Test(timeout = 8_000)
    fun `disconnect during identity verification prevents old television from returning`() = runBlocking {
        withTimeout(5_000) {
            val fixture = connected()
            val entered = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)
            val replacement = FakeDadb("delayed-candidate", beforeReply = { command ->
                if (command == "getprop ro.serialno") {
                    entered.complete(Unit)
                    check(release.await(2, TimeUnit.SECONDS)) { "Identity gate was not released" }
                }
            })
            fixture.transport.enqueue(replacement)
            val recovery = async(Dispatchers.Default) { fixture.session.repairControl(fixture.binding) }
            try {
                entered.await()
                fixture.session.disconnect()
                assertFalse(fixture.session.matches(fixture.binding))
                release.countDown()

                assertTrue(recovery.await().isFailure)

                assertSame(ConnState.Idle, fixture.session.state.value)
                assertNull(fixture.session.device.value)
                assertTrue(runCatching { fixture.session.binding() }.isFailure)
                assertTrue(replacement.closed.get())
                assertEquals(1, replacement.closeCalls.get())
                assertTrue(fixture.old.closed.get())
            } finally {
                release.countDown()
                recovery.cancel()
                recovery.join()
                fixture.session.disconnect()
            }
        }
    }

    @Test(timeout = 8_000)
    fun `healthy repeated probes do not request another transport or mutate page state`() = runBlocking {
        withTimeout(5_000) {
            val fixture = connected()
            try {
                repeat(5) {
                    assertTrue(fixture.session.probe(fixture.binding))
                    assertPageSessionUnchanged(fixture)
                }
                assertEquals(1, fixture.transport.controlCalls.get())
                assertEquals(listOf(45_000), fixture.transport.authorizationTimeouts.toList())
                assertFalse(fixture.old.closed.get())
                assertTrue(fixture.transport.readTimeouts.any { it.first === fixture.old && it.second == 3_000 })
            } finally {
                fixture.session.disconnect()
            }
        }
    }

    @Test(timeout = 8_000)
    fun `cancelling repair rethrows cancellation and closes candidate without clearing pages`() = runBlocking {
        withTimeout(5_000) {
            val fixture = connected()
            val entered = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)
            val cancellationDelivered = AtomicBoolean(false)
            val returnedNormally = AtomicBoolean(false)
            val replacement = FakeDadb("cancelled-candidate", beforeReply = { command ->
                if (command == "getprop ro.serialno") {
                    entered.complete(Unit)
                    check(release.await(2, TimeUnit.SECONDS)) { "Cancellation gate was not released" }
                }
            })
            fixture.transport.enqueue(replacement)
            val recovery = launch(Dispatchers.Default) {
                try {
                    fixture.session.repairControl(fixture.binding)
                    returnedNormally.set(true)
                } catch (cancelled: CancellationException) {
                    cancellationDelivered.set(true)
                    throw cancelled
                }
            }
            try {
                entered.await()
                recovery.cancel(CancellationException("User cancelled repair"))
                release.countDown()
                recovery.join()

                assertTrue(recovery.isCancelled)
                assertTrue(cancellationDelivered.get())
                assertFalse(returnedNormally.get())
                assertTrue(replacement.closed.get())
                assertEquals(1, replacement.closeCalls.get())
                assertFalse(fixture.old.closed.get())
                assertPageSessionUnchanged(fixture)
                assertEquals("old-control", fixture.session.shellBound(fixture.binding, "echo control-marker").trim())
            } finally {
                release.countDown()
                recovery.cancel()
                recovery.join()
                fixture.session.disconnect()
            }
        }
    }

    private companion object {
        const val HOST = "192.0.2.10"
        const val PORT = 5555
        const val SERIAL_A = "test-tv-serial-a"
    }
}
