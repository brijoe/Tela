package app.tela

import app.tela.feature.cast.NalSplitter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class NalSplitterTest {

    private fun nal(vararg bytes: Int): ByteArray = bytes.map { it.toByte() }.toByteArray()

    private val sps = nal(0, 0, 0, 1, 0x67, 0x42, 0x00)
    private val pps = nal(0, 0, 0, 1, 0x68, 0xCE)
    private val idr = nal(0, 0, 0, 1, 0x65, 0x88, 0x84, 0x00)
    private val next = nal(0, 0, 0, 1, 0x41, 0x9A)

    @Test
    fun `emits complete NAL units`() {
        val out = mutableListOf<ByteArray>()
        val splitter = NalSplitter()
        val all = sps + pps + idr + next
        splitter.feed(all, all.size) { out += it }

        assertEquals(3, out.size)
        assertArrayEquals(sps, out[0])
        assertArrayEquals(pps, out[1])
        assertArrayEquals(idr, out[2])
    }

    @Test
    fun `handles NAL units split across chunks`() {
        val out = mutableListOf<ByteArray>()
        val splitter = NalSplitter()
        val all = sps + pps + idr + next
        var offset = 0
        while (offset < all.size) {
            val size = minOf(3, all.size - offset)
            splitter.feed(all.copyOfRange(offset, offset + size), size) { out += it }
            offset += size
        }
        assertEquals(3, out.size)
        assertArrayEquals(idr, out[2])
    }

    @Test
    fun `flush emits final static frame once`() {
        val out = mutableListOf<ByteArray>()
        val splitter = NalSplitter()
        val stream = sps + pps + idr
        stream.forEach { value -> splitter.feed(byteArrayOf(value), 1) { out += it } }
        assertEquals(2, out.size)
        splitter.flush { out += it }
        splitter.flush { out += it }
        assertEquals(3, out.size)
        assertArrayEquals(sps, out[0])
        assertArrayEquals(pps, out[1])
        assertArrayEquals(idr, out[2])
    }

    @Test
    fun `flush ignores empty and incomplete headers`() {
        val out = mutableListOf<ByteArray>()
        val splitter = NalSplitter()
        splitter.flush { out += it }
        val header = nal(0, 0, 0, 1)
        splitter.feed(header, header.size) { out += it }
        splitter.flush { out += it }
        assertEquals(0, out.size)
    }

    @Test
    fun `supports three byte start codes`() {
        val out = mutableListOf<ByteArray>()
        val splitter = NalSplitter()
        val a = nal(0, 0, 1, 0x67, 0x11)
        val b = nal(0, 0, 1, 0x65, 0x22)
        val c = nal(0, 0, 1, 0x41, 0x33)
        val all = a + b + c
        splitter.feed(all, all.size) { out += it }

        assertEquals(2, out.size)
        assertArrayEquals(a, out[0])
        assertArrayEquals(b, out[1])
    }
}
