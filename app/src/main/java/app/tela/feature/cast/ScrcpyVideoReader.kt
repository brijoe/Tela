package app.tela.feature.cast

import java.io.DataInputStream
import java.io.InputStream

internal sealed interface VideoPacket {
    data class Session(val width: Int, val height: Int) : VideoPacket
    data class Frame(val ptsUs: Long, val config: Boolean, val keyFrame: Boolean, val bytes: ByteArray) : VideoPacket
}

internal class ScrcpyVideoReader(stream: InputStream) {
    private val input = DataInputStream(stream)

    fun readHeader() {
        check(input.readUnsignedByte() == 0) { "Invalid video handshake" }
        check(input.readInt() == 0x68323634) { "TV did not start an H.264 stream" }
    }

    fun readPacket(): VideoPacket {
        val flags = input.readLong()
        val size = input.readInt()
        if (flags < 0) {
            val width = flags.toInt()
            check(width in 1..8192 && size in 1..8192) { "Invalid video dimensions: ${width}x$size" }
            return VideoPacket.Session(width, size)
        }
        check(size in 1..(8 * 1024 * 1024)) { "Invalid video packet length: $size" }
        val payload = ByteArray(size)
        input.readFully(payload)
        return VideoPacket.Frame(
            ptsUs = flags and ((1L shl 61) - 1),
            config = flags and (1L shl 62) != 0L,
            keyFrame = flags and (1L shl 61) != 0L,
            bytes = payload,
        )
    }
}
