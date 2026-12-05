package app.tela

import app.tela.feature.cast.ScrcpyVideoReader
import app.tela.feature.cast.VideoPacket
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.EOFException
import org.junit.Assert.*
import org.junit.Test

class ScrcpyVideoReaderTest {
    private fun stream(maxReadBytes: Int = Int.MAX_VALUE, build: DataOutputStream.() -> Unit): ScrcpyVideoReader {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.writeByte(0)
            output.writeInt(0x68323634)
            output.build()
        }
        val input = object : ByteArrayInputStream(bytes.toByteArray()) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                super.read(buffer, offset, minOf(length, maxReadBytes))
        }
        return ScrcpyVideoReader(input).also { it.readHeader() }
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
    fun `short reads keep consecutive session config and video packets separate`() {
        val config = byteArrayOf(0, 0, 0, 1, 0x67, 3, 0, 0, 1, 0x68, 4)
        val key = byteArrayOf(0, 0, 1, 0x65, 7)
        val delta = byteArrayOf(0, 0, 0, 1, 0x41, 9)
        for (maxReadBytes in 1..3) {
            val reader = stream(maxReadBytes) {
                writeLong(Long.MIN_VALUE or 1280L)
                writeInt(720)
                writeLong(1L shl 62)
                writeInt(config.size)
                write(config)
                writeLong((1L shl 61) or 1234L)
                writeInt(key.size)
                write(key)
                writeLong(4567L)
                writeInt(delta.size)
                write(delta)
            }
            assertEquals(VideoPacket.Session(1280, 720), reader.readPacket())
            val configPacket = reader.readPacket() as VideoPacket.Frame
            assertTrue(configPacket.config)
            assertFalse(configPacket.keyFrame)
            assertArrayEquals(config, configPacket.bytes)
            val keyPacket = reader.readPacket() as VideoPacket.Frame
            assertTrue(keyPacket.keyFrame)
            assertFalse(keyPacket.config)
            assertEquals(1234L, keyPacket.ptsUs)
            assertArrayEquals(key, keyPacket.bytes)
            val deltaPacket = reader.readPacket() as VideoPacket.Frame
            assertFalse(deltaPacket.keyFrame)
            assertFalse(deltaPacket.config)
            assertEquals(4567L, deltaPacket.ptsUs)
            assertArrayEquals(delta, deltaPacket.bytes)
            assertTrue(runCatching { reader.readPacket() }.exceptionOrNull() is EOFException)
        }
    }

    @Test
    fun `rejects every truncated frame header without producing a frame`() {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.writeLong(1234L)
            output.writeInt(4)
        }
        val header = bytes.toByteArray()
        for (length in 0 until header.size) {
            val reader = stream { write(header, 0, length) }
            assertTrue("header length $length", runCatching { reader.readPacket() }.exceptionOrNull() is EOFException)
        }
    }

    @Test
    fun `rejects wrong codec and invalid handshake`() {
        assertTrue(runCatching { ScrcpyVideoReader(ByteArrayInputStream(byteArrayOf(1))).readHeader() }.isFailure)
        assertTrue(runCatching {
            ScrcpyVideoReader(ByteArrayInputStream(byteArrayOf(0, 0, 0, 0, 0))).readHeader()
        }.isFailure)
    }
}
