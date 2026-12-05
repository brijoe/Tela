package app.tela.feature.cast

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * 把 screenrecord 产出的 Annex-B H.264 直接喂给 MediaCodec 硬解，输出到 Surface。
 * 第一帧前会先拿到 SPS/PPS，作为 csd 配置给解码器。
 */
class H264CastDecoder(
    private val surface: Surface,
    private val width: Int,
    private val height: Int,
) {
    private var codec: MediaCodec? = null
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var ptsUs = 0L
    private var frames = 0

    val frameCount: Int get() = frames

    fun feed(nal: ByteArray) {
        val type = nalType(nal)
        when (type) {
            7 -> sps = nal
            8 -> pps = nal
            else -> {
                if (codec == null) {
                    val s = sps ?: return
                    val p = pps ?: return
                    start(s, p)
                }
                decode(nal, type)
            }
        }
    }

    private fun start(spsNal: ByteArray, ppsNal: ByteArray) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
        format.setByteBuffer("csd-0", ByteBuffer.wrap(spsNal))
        format.setByteBuffer("csd-1", ByteBuffer.wrap(ppsNal))
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 2 * 1024 * 1024)
        val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        c.configure(format, surface, null, 0)
        c.start()
        codec = c
    }

    private fun decode(nal: ByteArray, type: Int) {
        val c = codec ?: return
        var index = c.dequeueInputBuffer(10_000)
        var retries = 0
        while (index < 0 && retries++ < 100) {
            drain(c)
            index = c.dequeueInputBuffer(10_000)
        }
        check(index >= 0) { "Video decoder input stalled" }
        val buffer = checkNotNull(c.getInputBuffer(index))
        check(nal.size <= buffer.capacity()) { "Video packet exceeds decoder input capacity: ${nal.size}" }
        buffer.clear()
        buffer.put(nal)
        val flags = if (type == 5) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
        c.queueInputBuffer(index, 0, nal.size, ptsUs, flags)
        ptsUs += 33_333
        drain(c)
    }

    private fun drain(c: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val out = c.dequeueOutputBuffer(info, 10_000)
            when {
                out >= 0 -> {
                    c.releaseOutputBuffer(out, true)
                    frames++
                }
                out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                out == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                else -> return
            }
        }
    }

    fun release() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        codec = null
        sps = null
        pps = null
    }

    private fun nalType(nal: ByteArray): Int {
        val offset = startCodeLength(nal)
        return if (offset < nal.size) (nal[offset].toInt() and 0x1F) else -1
    }

    private fun startCodeLength(nal: ByteArray): Int = when {
        nal.size >= 4 && nal[0] == 0.toByte() && nal[1] == 0.toByte() && nal[2] == 0.toByte() && nal[3] == 1.toByte() -> 4
        nal.size >= 3 && nal[0] == 0.toByte() && nal[1] == 0.toByte() && nal[2] == 1.toByte() -> 3
        else -> 0
    }

}

/**
 * 从字节流里切出 Annex-B 的 NAL 单元，保留起始码。
 */
class NalSplitter {

    private val acc = ByteArrayOutputStream(256 * 1024)

    fun feed(chunk: ByteArray, length: Int, onNal: (ByteArray) -> Unit) {
        acc.write(chunk, 0, length)
        val data = acc.toByteArray()

        var search = 0
        var keepFrom = -1
        while (true) {
            val sc = findStartCode(data, search)
            if (sc < 0) {
                // 没有完整起始码时，末尾可能是被切断的 00 00 00/01，必须留着等下一块
                keepFrom = if (search > 0) search else maxOf(0, data.size - 3)
                break
            }
            val next = findStartCode(data, sc + startCodeLen(data, sc))
            if (next < 0) {
                keepFrom = sc
                break
            }
            if (next > sc) onNal(data.copyOfRange(sc, next))
            search = next
            keepFrom = next
        }

        acc.reset()
        if (keepFrom in 0 until data.size) {
            acc.write(data, keepFrom, data.size - keepFrom)
        }
    }

    fun flush(onNal: (ByteArray) -> Unit) {
        val pending = acc.toByteArray()
        acc.reset()
        val offset = findStartCode(pending, 0)
        if (offset >= 0 && pending.size > offset + startCodeLen(pending, offset)) {
            onNal(pending.copyOfRange(offset, pending.size))
        }
    }

    private fun findStartCode(data: ByteArray, from: Int): Int {
        var i = from
        while (i + 2 < data.size) {
            if (startCodeLen(data, i) > 0) return i
            i++
        }
        return -1
    }

    private fun startCodeLen(data: ByteArray, i: Int): Int = when {
        i + 3 < data.size && data[i] == 0x00.toByte() && data[i + 1] == 0x00.toByte() &&
            data[i + 2] == 0x00.toByte() && data[i + 3] == 0x01.toByte() -> 4
        i + 2 < data.size && data[i] == 0x00.toByte() && data[i + 1] == 0x00.toByte() &&
            data[i + 2] == 0x01.toByte() -> 3
        else -> 0
    }
}
