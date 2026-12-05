package app.tela.core.data

import app.tela.core.adb.TvBinding
import app.tela.core.adb.TvSession
import dadb.Dadb
import app.tela.core.adb.AdbSocketClient
import dadb.SyncResult
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.ForwardingSource
import okio.source

internal class ApkInstallFailure(val resultUnknown: Boolean, message: String) : IOException(message)
internal class ApkDeadlineExceeded : IOException("Operation exceeded its total deadline")

/** Runs a real deadline beside blocking I/O. Closing the socket, not cancelling a wrapper, unblocks dadb. */
internal class ApkBlockingDeadline {
    suspend fun <T> run(timeoutMs: Long, close: () -> Unit, operation: suspend () -> T): T {
        require(timeoutMs > 0)
        val context = currentCoroutineContext()
        val expired = AtomicBoolean(false)
        val closed = AtomicBoolean(false)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        val watcher = scheduler.scheduleAtFixedRate({
            if (!context.isActive || System.nanoTime() >= deadline) {
                if (context.isActive) expired.set(true)
                if (closed.compareAndSet(false, true)) runCatching(close)
            }
        }, 0, 25, TimeUnit.MILLISECONDS)
        try {
            val result = operation()
            context.ensureActive()
            if (expired.get()) throw ApkDeadlineExceeded()
            return result
        } catch (error: Exception) {
            context.ensureActive()
            if (expired.get()) throw ApkDeadlineExceeded()
            throw error
        } finally {
            watcher.cancel(false)
        }
    }

    companion object {
        private val scheduler = Executors.newScheduledThreadPool(2) { runnable ->
            Thread(runnable, "tela-apk-deadline").apply { isDaemon = true }
        }
    }
}

internal class ApkInstaller(private val session: TvSession, private val tasks: DeviceTaskRegistry) {
    suspend fun install(
        file: File,
        binding: TvBinding,
        label: String,
        onProgress: (ApkInstallPhase, Long, Long) -> Unit,
    ) {
        tasks.run(binding, label) { taskProgress ->
            val taskContext = currentCoroutineContext()
            withContext(Dispatchers.IO) {
                val connectionRef = AtomicReference<Dadb?>(null)
                var committed = false
                var confirmedSuccess = false
                val remote = "/data/local/tmp/tela-install-${UUID.randomUUID()}.apk"
                val deadline = ApkBlockingDeadline()
                fun forceClose() {
                    val connection = connectionRef.get() ?: return
                    runCatching { connection.close() }
                }
                try {
                    val size = file.length()
                    check(size in 1..MAX_APK_SIZE) { "Invalid prepared APK size" }
                    onProgress(ApkInstallPhase.CONNECTING, 0, size)
                    deadline.run(UPLOAD_DEADLINE_MS, ::forceClose) {
                        val connection = session.openBound(binding, 0)
                        connectionRef.set(connection)
                        AdbSocketClient.allowIdleReads(connection)
                        taskContext.ensureActive()
                        check(session.matches(binding)) { "Selected TV changed" }
                        onProgress(ApkInstallPhase.UPLOADING, 0, size)
                        var transferred = 0L
                        file.source().use { source ->
                            val counted = object : ForwardingSource(source) {
                                override fun read(sink: Buffer, byteCount: Long): Long {
                                    taskContext.ensureActive()
                                    check(session.matches(binding)) { "Selected TV changed" }
                                    val read = super.read(sink, byteCount)
                                    if (read > 0) {
                                        transferred += read
                                        taskProgress.update(transferred, size)
                                        onProgress(ApkInstallPhase.UPLOADING, transferred, size)
                                    }
                                    return read
                                }
                            }
                            check(connection.push(counted, remote, 420, System.currentTimeMillis() / 1000) is SyncResult.Success) {
                                "TV APK upload failed"
                            }
                        }
                        check(transferred == size) { "APK upload was incomplete" }
                    }
                    taskContext.ensureActive()
                    check(session.matches(binding)) { "Selected TV changed" }
                    val connection = checkNotNull(connectionRef.get())
                    onProgress(ApkInstallPhase.INSTALLING, size, size)
                    val result = deadline.run(INSTALL_DEADLINE_MS, ::forceClose) {
                        taskContext.ensureActive()
                        committed = true
                        connection.shell("pm install -r '$remote'")
                    }
                    when (parseApkPmResult(result.exitCode, result.allOutput)) {
                        ApkPmResult.SUCCESS -> confirmedSuccess = true
                        ApkPmResult.FAILURE -> throw ApkInstallFailure(false, result.allOutput.trim().takeLast(1200))
                        ApkPmResult.UNKNOWN -> throw ApkInstallFailure(true, result.allOutput.trim().takeLast(1200).ifBlank { "TV returned no conclusive installation result" })
                    }
                    taskContext.ensureActive()
                    check(session.matches(binding)) { "Selected TV changed before result was delivered" }
                    onProgress(ApkInstallPhase.SUCCEEDED, size, size)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: ApkInstallFailure) {
                    throw failure
                } catch (failure: Exception) {
                    throw ApkInstallFailure(committed && !confirmedSuccess, failure.message ?: failure.javaClass.simpleName)
                } finally {
                    forceClose()
                    runCatching { connectionRef.getAndSet(null)?.close() }
                    // Exact managed path only. If disconnected, cleanup may be deferred rather than replaying install.
                    withContext(NonCancellable + Dispatchers.IO) {
                        if (session.matches(binding)) runCatching {
                            session.openBound(binding, 5_000).use { cleanup -> cleanup.shell("rm -f '$remote'") }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val MAX_APK_SIZE = 512L * 1024 * 1024
        const val UPLOAD_DEADLINE_MS = 3L * 60 * 1000
        const val INSTALL_DEADLINE_MS = 2L * 60 * 1000
    }
}
