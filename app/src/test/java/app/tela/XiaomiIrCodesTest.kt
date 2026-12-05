package app.tela

import app.tela.feature.ir.IrKey
import app.tela.feature.ir.XiaomiIrCodes
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class XiaomiIrCodesTest {
    // Xiaomi's capture family uses four pulse-distance symbols with roughly 294us steps.
    // Match total mark+space durations so small receiver timing offsets do not hide duplicate keys.
    private fun signature(key: IrKey): Int {
        val waveform = XiaomiIrCodes.pattern(key)
        assertEquals(24, waveform.size)
        var result = 0
        for (offset in 2 until 22 step 2) {
            val distance = waveform[offset] + waveform[offset + 1]
            val symbol = ((distance - 1174) / 294.0).roundToInt()
            assertTrue(symbol in 0..3)
            assertTrue(abs(distance - (1174 + 294 * symbol)) <= 100)
            result = (result shl 2) or symbol
        }
        return result
    }

    @Test fun `Home matches independent repeated capture instead of OK`() {
        assertEquals(0x86086, signature(IrKey.HOME))
        assertEquals(0x860d3, signature(IrKey.OK))
        assertNotEquals(signature(IrKey.HOME), signature(IrKey.OK))
    }

    @Test fun `no two distinct controls send same normalized command`() {
        val signatures = IrKey.entries.map { signature(it) }
        assertEquals(IrKey.entries.size, signatures.toSet().size)
    }

    @Test fun `all keys have valid short mark space patterns`() {
        for (key in IrKey.entries) {
            val pattern = XiaomiIrCodes.pattern(key)
            assertEquals(0, pattern.size % 2)
            assertTrue(pattern.all { it > 0 })
            assertTrue(pattern.last() in 5000..20000)
            assertTrue(pattern.sum() in 25000..35000)
        }
    }

    @Test fun `returned pattern cannot mutate the shared code table`() {
        val pattern = XiaomiIrCodes.pattern(IrKey.HOME)
        val original = pattern[0]
        pattern[0] = 1
        assertEquals(original, XiaomiIrCodes.pattern(IrKey.HOME)[0])
    }
}
