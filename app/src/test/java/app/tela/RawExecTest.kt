package app.tela

import app.tela.core.adb.rawExecService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RawExecTest {
    @Test
    fun `screenrecord executes a program rather than an Android service`() {
        val destination = rawExecService(listOf("screenrecord", "--output-format=h264", "-"))
        assertEquals("exec:'screenrecord' '--output-format=h264' '-'", destination)
        assertFalse(destination.startsWith("exec:cmd"))
    }

    @Test
    fun `arguments are individually shell quoted`() {
        assertEquals("exec:'tool' 'a b' 'it'\\''s' '' ';echo unexpected'",
            rawExecService(listOf("tool", "a b", "it's", "", ";echo unexpected")))
    }

    @Test
    fun `empty executable and null bytes are rejected`() {
        assertTrue(runCatching { rawExecService(emptyList()) }.isFailure)
        assertTrue(runCatching { rawExecService(listOf("")) }.isFailure)
        assertTrue(runCatching { rawExecService(listOf("tool", "a\u0000b")) }.isFailure)
    }
}
