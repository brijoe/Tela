package app.tela

import app.tela.core.data.TvTextPasteProtocol
import app.tela.core.data.validateTvPaste
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

/** All text now uses the same stdin paste protocol; no shell quoting or splitting remains. */
class TvTextCommandTest {
    private fun assertPasteRoundTrip(value: String) {
        validateTvPaste(value, clipboardConsent = true)
        val request = TvTextPasteProtocol.request(value)
        assertTrue(request.startsWith("paste "))
        assertTrue(request.endsWith("\n"))
        assertEquals(1, request.count { it == '\n' })
        val payload = request.removePrefix("paste ").dropLast(1)
        assertTrue(payload.matches(Regex("[A-Za-z0-9+/]+={0,2}")))
        assertEquals(value, String(Base64.getDecoder().decode(payload), Charsets.UTF_8))
    }

    @Test fun `ASCII email punctuation passes unchanged through the paste protocol`() {
        assertPasteRoundTrip("first.last+tag_test-user@example.com")
    }

    @Test fun `leading trailing and repeated spaces stay unchanged`() {
        assertPasteRoundTrip("  Hello  world  ")
        assertPasteRoundTrip("a b@example.com")
    }

    @Test fun `quotes dollar substitutions backticks and shell punctuation remain text data`() {
        for (value in listOf(
            "O'Reilly@example.com", "'", "abc'; reboot; echo 'x",
            "mail+\$(id); `reboot` & | > < # ! \"quoted\" \\ tail",
        )) assertPasteRoundTrip(value)
    }

    @Test fun `literal percent s is not decoded as space or split into multiple requests`() {
        for (value in listOf("user%s@example.com", "%s", "%s%s", "%%s", "%%%s", "%s%%s", "100% %S %x %% %")) {
            assertPasteRoundTrip(value)
        }
    }

    @Test fun `percent s quotes and surrounding spaces remain literal together`() {
        assertPasteRoundTrip("a'%s' b")
        assertPasteRoundTrip("  %s  ")
    }

    @Test fun `printable ASCII Chinese mixed text and emoji share the same protocol`() {
        assertPasteRoundTrip((0x20..0x7E).map { it.toChar() }.joinToString(""))
        assertPasteRoundTrip("中文输入")
        assertPasteRoundTrip("中'文; \$(id) %s \uD83D\uDE00")
        assertPasteRoundTrip("e\u0301")
        assertPasteRoundTrip("\uD83D\uDC69\u200D\uD83D\uDCBB")
    }

    @Test fun `maximum length percent s input remains one lossless paste payload`() {
        assertPasteRoundTrip("%s".repeat(512))
    }
}
