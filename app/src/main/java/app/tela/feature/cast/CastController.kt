package app.tela.feature.cast

import android.content.Context
import android.view.Surface
import app.tela.core.adb.TvSession
import app.tela.core.adb.rawExecService
import app.tela.core.model.CastQuality
import dadb.AdbStream
import dadb.AdbStreamOpenException
import dadb.Dadb
import dadb.SyncResult
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class CastController(private val helpers: app.tela.core.data.TvHelpers, private val session: TvSession) {
    private val binding = session.binding()
    private val active = AtomicBoolean(false)
    private var job: Job? = null
    private val teardownScope = CoroutineScope(Dispatchers.IO)
    @Volatile private var connection: Dadb? = null

    fun start(
        scope: CoroutineScope,
        surface: Surface,
        quality: CastQuality,
        onFirstFrame: () -> Unit,
        onError: (String) -> Unit,
    ) {
        check(active.compareAndSet(false, true))
        job = scope.launch(Dispatchers.IO) {
            var transport: Dadb? = null
            var process: AdbStream? = null
            var video: AdbStream? = null
            var decoder: AvcFrameDecoder? = null
            var watchdog: Job? = null
            var logReader: Job? = null
            val firstFrame = AtomicBoolean(false)
            val failure = AtomicReference<Throwable?>(null)
            val logTail = AtomicReference("")
            try {
                transport = session.openBound(binding, 0)
                connection = transport
                check(active.get()) { "Cast cancelled" }
                val remote = helpers.ensureVideo(transport)
                currentCoroutineContext().ensureActive()
                check(session.matches(binding) && active.get()) { "TV changed; preview cancelled" }
                val scid = SecureRandom().nextInt(Int.MAX_VALUE)
                val suffix = scid.toString(16).padStart(8, '0')
                val command = listOf(
                    "env", "CLASSPATH=$remote", "app_process", "/", "com.genymobile.scrcpy.Server", VERSION,
                    "scid=$suffix", "audio=false", "control=false", "tunnel_forward=true", "video_codec=h264",
                    "max_size=${quality.width}", "video_bit_rate=${quality.bitRate}", "max_fps=30",
                    "send_device_meta=false", "send_dummy_byte=true", "send_stream_meta=true", "send_frame_meta=true",
                    "power_on=false", "cleanup=false",
                )
                process = transport.open(rawExecService(command))
                val processOutput = process
                logReader = launch {
                    runCatching {
                        while (isActive) {
                            val line = processOutput.source.readUtf8Line() ?: break
                            logTail.set((logTail.get() + "\n" + line).takeLast(2000))
                        }
                    }
                }
                val dedicatedConnection = transport
                watchdog = launch {
                    delay(25_000)
                    if (!firstFrame.get()) {
                        failure.compareAndSet(null, IllegalStateException("25 秒内未显示电视画面 / No video frame within 25 seconds"))
                        runCatching { dedicatedConnection.close() }
                    }
                }
                for (attempt in 0 until 80) {
                    if (!active.get()) throw CancellationException("Cast stopped")
                    try {
                        video = transport.open("localabstract:scrcpy_$suffix")
                        break
                    } catch (_: AdbStreamOpenException) {
                        delay(100)
                    }
                }
                val stream = checkNotNull(video) { "TV capture helper did not open a video socket. ${logTail.get()}" }
                val reader = ScrcpyVideoReader(stream.source.inputStream())
                reader.readHeader()
                app.tela.core.adb.AdbSocketClient.allowIdleReads(transport)
                while (active.get() && isActive) {
                    when (val packet = reader.readPacket()) {
                        is VideoPacket.Session -> {
                            decoder?.release()
                            decoder = AvcFrameDecoder(
                                surface, packet.width, packet.height, this,
                                onFirstFrame = {
                                    if (firstFrame.compareAndSet(false, true)) {
                                        watchdog?.cancel()
                                        scope.launch(Dispatchers.Main) { if (active.get()) onFirstFrame() }
                                    }
                                },
                                onFailure = { error ->
                                    failure.compareAndSet(null, error)
                                    runCatching { dedicatedConnection.close() }
                                },
                            )
                        }
                        is VideoPacket.Frame -> checkNotNull(decoder) { "Missing video session dimensions" }.feed(packet)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (active.get()) {
                    val cause = failure.get() ?: error
                    val message = cause.message ?: cause.javaClass.simpleName
                    withContext(Dispatchers.Main) { if (active.get()) onError(message) }
                }
            } finally {
                active.set(false)
                watchdog?.cancel()
                logReader?.cancel()
                withContext(NonCancellable + Dispatchers.IO) {
                    decoder?.release()
                    runCatching { video?.close() }
                    runCatching { process?.close() }
                    runCatching { transport?.close() }
                }
                connection = null
            }
        }
    }

    fun stop() {
        active.set(false)
        job?.cancel()
        val transport = connection
        teardownScope.launch { runCatching { transport?.close() } }
    }

    companion object {
        const val VERSION = "5.0.1"
        const val ASSET = "scrcpy-server-v5.0.1.jar"
        const val SHA256 = "764eb6f79811d5211fe9df341120882ba9994c7a61b897d7bf3fb662e53bc536"
    }
}
