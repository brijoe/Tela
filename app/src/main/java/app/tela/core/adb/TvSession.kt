package app.tela.core.adb

import android.content.Context
import android.os.SystemClock
import app.tela.core.model.ConnState
import app.tela.core.model.FailureKind
import app.tela.core.model.TvDevice
import dadb.AdbConnectException
import dadb.AdbKeyPair
import dadb.AdbStream
import dadb.Dadb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException

class AdbCommandException(message: String) : Exception(message)

/**
 * 一条 TV 连接的生命周期：握手、执行命令、开子流（投屏用）、断线重连。
 * 上层只依赖这个类，不直接碰 dadb。
 */
class TvSession(private val context: Context) {

    private val lock = Mutex()
    private val commandLock = Mutex()
    @Volatile private var dadb: Dadb? = null
    private val generation = java.util.concurrent.atomic.AtomicLong(0)
    private var keyPair: AdbKeyPair? = null

    private val _state = MutableStateFlow<ConnState>(ConnState.Idle)
    val state: StateFlow<ConnState> = _state.asStateFlow()

    private val _device = MutableStateFlow<TvDevice?>(null)
    val device: StateFlow<TvDevice?> = _device.asStateFlow()

    val isConnected: Boolean get() = _state.value is ConnState.Connected

    @Synchronized
    private fun keys(): AdbKeyPair {
        keyPair?.let { return it }
        return AdbIdentity.load(File(context.filesDir, "adb")).also { keyPair = it }
    }

    suspend fun connect(device: TvDevice): Result<Unit> {
        val current = _state.value as? ConnState.Connected
        if (current?.device?.host == device.host && current.device.port == device.port) return Result.success(Unit)
        val request = generation.incrementAndGet()
        return lock.withLock {
            if (generation.get() != request) return@withLock Result.failure(AdbCommandException("Connection superseded"))
            _state.value = ConnState.Connecting
            _device.value = device
            withContext(Dispatchers.IO) {
                var candidate: Dadb? = null
                try {
                    closeQuietly()
                    val connection = AdbSocketClient.connect(device.host, device.port, keys(), 45_000)
                    candidate = connection
                    val probe = connection.shell("echo tela-ok")
                    check(probe.exitCode == 0 && probe.output.contains("tela-ok")) { "TV authorization failed" }
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (generation.get() != request) throw kotlinx.coroutines.CancellationException("Connection superseded")
                    val pingStart = SystemClock.elapsedRealtime()
                    connection.shell("echo tela-ok")
                    val latency = SystemClock.elapsedRealtime() - pingStart
                    val model = connection.shell("getprop ro.product.model").output.trim()
                    val identity = readIdentity(connection, device)
                    if (device.id.startsWith("tv-") && identity != device.id) {
                        throw AdbCommandException("TV identity changed at this address; update the saved TV address")
                    }
                    val named = device.copy(
                        id = identity,
                        name = if (model.isNotBlank() && model != "unknown") model else device.name,
                    )
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (generation.get() != request) throw kotlinx.coroutines.CancellationException("Connection superseded")
                    AdbSocketClient.setReadTimeout(connection, 10_000)
                    dadb = connection
                    _device.value = named
                    _state.value = ConnState.Connected(named, latency)
                    Result.success(Unit)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (generation.get() == request) _state.value = ConnState.Failed(error.toFailureKind(), error.message)
                    Result.failure(error)
                } finally {
                    if (candidate !== dadb) runCatching { candidate?.close() }
                }
            }
        }
    }

    suspend fun disconnect() {
        generation.incrementAndGet()
        _device.value = null
        _state.value = ConnState.Idle
        withContext(Dispatchers.IO) { closeQuietly() }
    }

    internal suspend fun probe(binding: TvBinding): Boolean = commandLock.withLock {
        withContext(Dispatchers.IO) {
            if (!matches(binding)) return@withContext false
            val connection = dadb ?: return@withContext false
            try {
                AdbSocketClient.setReadTimeout(connection, 3_000)
                val result = connection.shell("echo tela-ok")
                matches(binding) && result.exitCode == 0 && result.output.trim() == "tela-ok"
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { false }
            finally { runCatching { AdbSocketClient.setReadTimeout(connection, 10_000) } }
        }
    }

    internal fun updateAlias(id: String, alias: String) {
        val state = _state.value as? ConnState.Connected ?: return
        if (state.device.id != id) return
        val renamed = state.device.copy(alias = alias)
        _device.value = renamed
        _state.value = state.copy(device = renamed)
    }

    internal fun binding(): TvBinding {
        val state = _state.value as? ConnState.Connected ?: throw AdbCommandException("not connected")
        return TvBinding(generation.get(), state.device)
    }

    internal fun matches(binding: TvBinding): Boolean =
        generation.get() == binding.generation && (_state.value as? ConnState.Connected)?.device?.id == binding.device.id

    internal fun openBound(binding: TvBinding, readTimeoutMs: Int = 15_000): Dadb {
        check(matches(binding)) { "TV changed; reopen this operation on the selected TV" }
        val connection = if (readTimeoutMs == 0) {
            AdbSocketClient.connect(binding.device.host, binding.device.port, keys())
        } else Dadb.create(binding.device.host, binding.device.port, keys(), 5_000, readTimeoutMs, true)
        try {
            if (binding.device.id.startsWith("tv-")) {
                check(readIdentity(connection, binding.device) == binding.device.id) { "TV identity changed at this address" }
            }
            check(matches(binding)) { "TV changed; operation cancelled" }
            return connection
        } catch (error: Throwable) {
            connection.close()
            throw error
        }
    }

    private fun readIdentity(connection: Dadb, device: TvDevice): String {
        val serial = connection.shell("getprop ro.serialno").output.trim()
            .ifBlank { connection.shell("getprop ro.boot.serialno").output.trim() }
        return tvIdentity(serial, device.host, device.port)
    }

    internal suspend fun shellBound(binding: TvBinding, command: String): String = commandLock.withLock {
        withContext(Dispatchers.IO) {
            check(matches(binding)) { "TV changed; operation cancelled" }
            val connection = dadb ?: throw AdbCommandException("not connected")
            val response = connection.shell(command)
            check(response.exitCode == 0) { response.allOutput }
            response.output
        }
    }

    private fun closeQuietly() {
        runCatching { dadb?.close() }
        dadb = null
    }
}

private fun Throwable.toFailureKind(): FailureKind {
    val chain = generateSequence(this) { it.cause }.take(8).toList()
    return when {
        chain.any { it is ConnectException } -> FailureKind.REFUSED
        chain.any { it is SocketTimeoutException } -> FailureKind.TIMEOUT
        chain.any { it.message?.contains("auth", ignoreCase = true) == true } -> FailureKind.AUTH
        chain.any { it.message?.contains("failed to connect", ignoreCase = true) == true } -> FailureKind.REFUSED
        else -> FailureKind.UNKNOWN
    }
}
