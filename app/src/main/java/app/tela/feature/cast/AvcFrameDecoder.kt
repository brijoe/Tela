package app.tela.feature.cast

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal class AvcFrameDecoder(
    surface: Surface,
    width: Int,
    height: Int,
    scope: CoroutineScope,
    onFirstFrame: () -> Unit,
    onFailure: (Throwable) -> Unit,
) {
    private val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private val output: Job
    private var basePts: Long? = null

    init {
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8 * 1024 * 1024)
            codec.configure(format, surface, null, 0)
            codec.start()
        } catch (failure: Throwable) {
            codec.release()
            throw failure
        }
        output = scope.launch(Dispatchers.IO) {
            try {
                val info = MediaCodec.BufferInfo()
                var firstFrame = true
                while (isActive) {
                    val index = codec.dequeueOutputBuffer(info, 10_000)
                    if (index >= 0) {
                        val render = info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                        codec.releaseOutputBuffer(index, render)
                        if (render && firstFrame) {
                            firstFrame = false
                            onFirstFrame()
                        }
                    }
                }
            } catch (failure: Throwable) {
                if (isActive) onFailure(failure)
            }
        }
    }

    fun feed(packet: VideoPacket.Frame) {
        var index = codec.dequeueInputBuffer(10_000)
        var retries = 0
        while (index < 0 && retries++ < 200) index = codec.dequeueInputBuffer(10_000)
        check(index >= 0) { "Video decoder input stalled" }
        val buffer = checkNotNull(codec.getInputBuffer(index))
        check(packet.bytes.size <= buffer.capacity()) { "Video packet exceeds decoder buffer capacity" }
        buffer.clear()
        buffer.put(packet.bytes)
        val flags = when {
            packet.config -> MediaCodec.BUFFER_FLAG_CODEC_CONFIG
            packet.keyFrame -> MediaCodec.BUFFER_FLAG_KEY_FRAME
            else -> 0
        }
        if (!packet.config && basePts == null) basePts = packet.ptsUs
        val pts = if (packet.config) 0L else (packet.ptsUs - (basePts ?: 0L)).coerceAtLeast(0L)
        codec.queueInputBuffer(index, 0, packet.bytes.size, pts, flags)
    }

    suspend fun release() {
        output.cancelAndJoin()
        runCatching { codec.stop() }
        codec.release()
    }
}
