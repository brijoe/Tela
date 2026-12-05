package app.tela

import app.tela.feature.cast.ScrcpyVideoReader
import app.tela.feature.cast.VideoPacket
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.*
import org.junit.Test

class ScrcpyVideoReaderTest {
    private fun stream(build: DataOutputStream.() -> Unit): ScrcpyVideoReader {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.writeByte(0)
            output.writeInt(0x68323634)
            output.build()
        }
        return ScrcpyVideoReader(ByteArrayInputStream(bytes.toByteArray())).also { it.readHeader() }
    }

    @Test
    fun `reads session dimensions from server version five`() {
        val reader = stream {
            writeLong(Long.MIN_VALUE or 1280L)
            writeInt(720)
        }
        assertEquals(VideoPacket.Session(1280, 720), reader.readPacket())
    }

    @Test
    fun `delivers sole static frame immediately without waiting for next NAL`() {
        val bytes = byteArrayOf(0, 0, 0, 1, 0x65, 7)
        val reader = stream {
            writeLong((1L shl 61) or 1234567L)
            writeInt(bytes.size)
            write(bytes)
        }
        val frame = reader.readPacket() as VideoPacket.Frame
        assertTrue(frame.keyFrame)
        assertFalse(frame.config)
        assertEquals(1234567L, frame.ptsUs)
        assertArrayEquals(bytes, frame.bytes)
    }

    @Test
    fun `reads codec config as single complete packet`() {
        val bytes = byteArrayOf(0, 0, 0, 1, 0x67, 0, 0, 0, 1, 0x68)
        val reader = stream {
            writeLong(1L shl 62)
            writeInt(bytes.size)
            write(bytes)
        }
        val frame = reader.readPacket() as VideoPacket.Frame
        assertTrue(frame.config)
        assertEquals(0L, frame.ptsUs)
        assertArrayEquals(bytes, frame.bytes)
    }

    @Test
    fun `rejects oversized packets before allocation`() {
        val reader = stream { writeLong(0L); writeInt(Int.MAX_VALUE) }
        assertTrue(runCatching { reader.readPacket() }.isFailure)
    }

    @Test
    fun `rejects truncated packet rather than feeding corrupt video`() {
        val reader = stream { writeLong(0L); writeInt(20); writeByte(1) }
        assertTrue(runCatching { reader.readPacket() }.isFailure)
    }

    @Test
    fun `rejects invalid video dimensions`() {
        val reader = stream { writeLong(Long.MIN_VALUE); writeInt(720) }
        assertTrue(runCatching { reader.readPacket() }.isFailure)
    }

    @Test
    fun `rejects wrong codec and invalid handshake`() {
        assertTrue(runCatching { ScrcpyVideoReader(ByteArrayInputStream(byteArrayOf(1))).readHeader() }.isFailure)
        assertTrue(runCatching {
            ScrcpyVideoReader(ByteArrayInputStream(byteArrayOf(0, 0, 0, 0, 0))).readHeader()
        }.isFailure)
    }
}
