package app.tela

import app.tela.core.data.TvTextPasteException
import app.tela.core.data.TvTextPasteProtocol
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class TvTextPasteProtocolTest {
    @Test fun `Chinese and emoji use strict UTF8 base64 on a single bounded stdin line`() {
        val value = "视控中文测试 123 😀"
        val request = TvTextPasteProtocol.request(value)
        assertTrue(request.startsWith("paste "))
        assertTrue(request.endsWith("\n"))
        assertEquals(1, request.count { it == '\n' })
        val payload = request.removePrefix("paste ").removeSuffix("\n")
        assertTrue(payload.all { it.isLetterOrDigit() || it in "+/=" })
        assertEquals(value, String(Base64.getDecoder().decode(payload), Charsets.UTF_8))
        assertFalse(request.contains("中文"))
    }

    @Test fun `shell syntax and percent escapes remain data inside base64`() {
        val value = "中文 %s ' \" \$(reboot) `id` ; & | > < \\"
        val request = TvTextPasteProtocol.request(value)
        val payload = request.substring(6, request.lastIndex)
        assertEquals(value, String(Base64.getDecoder().decode(payload), Charsets.UTF_8))
        assertFalse(request.contains("reboot"))
        assertFalse(request.contains(";"))
        assertFalse(request.contains("%s"))
    }

    @Test fun `leading and trailing Unicode whitespace is preserved around real text`() {
        val value = "  \u3000中文\u00a0  "
        val encoded = TvTextPasteProtocol.request(value).substringAfter("paste ").trimEnd('\n')
        assertEquals(value, String(Base64.getDecoder().decode(encoded), Charsets.UTF_8))
    }

    @Test fun `UTF16 length bound admits 1024 BMP chars and 512 complete emoji`() {
        assertTrue(TvTextPasteProtocol.request("中".repeat(1024)).isNotEmpty())
        assertTrue(TvTextPasteProtocol.request("😀".repeat(512)).isNotEmpty())
        badRequest("中".repeat(1025))
        badRequest("😀".repeat(513))
    }

    @Test fun `blank payloads and Unicode whitespace only are rejected before transmission`() {
        for (value in listOf("", " ", "\u3000", "\u00a0", " \u3000\u00a0 ")) badRequest(value)
    }

    @Test fun `control characters are rejected rather than adding another request line`() {
        for (code in (0..31) + (127..159)) badRequest("中${code.toChar()}文")
    }

    @Test fun `Unicode line and paragraph separators cannot submit multiline text`() {
        badRequest("中\u2028文")
        badRequest("中\u2029文")
    }

    @Test fun `unpaired UTF16 surrogates are not silently replaced`() {
        for (value in listOf("\uD800", "\uDC00", "中\uD800文", "\uDC00\uD800")) badRequest(value)
    }

    @Test fun `request wire size is bounded independently of character count`() {
        val payload = TvTextPasteProtocol.request("中".repeat(1024))
        val bytes = Base64.getDecoder().decode(payload.substring(6).trimEnd('\n'))
        assertEquals(3072, bytes.size)
        assertTrue(bytes.size <= TvTextPasteProtocol.MAX_UTF8_BYTES)
        assertTrue(payload.length <= 6 + ((TvTextPasteProtocol.MAX_UTF8_BYTES + 2) / 3) * 4 + 1)
    }

    @Test fun `only exact ready and request acknowledgement are accepted`() {
        TvTextPasteProtocol.checkReady("TELA_TEXT_READY 1")
        TvTextPasteProtocol.checkResult("PASTE_REQUESTED")
        for (line in listOf(null, "TELA_TEXT_READY 2", "TELA_TEXT_READY 1 extra", "OK")) {
            val error = assertThrows(TvTextPasteException::class.java) { TvTextPasteProtocol.checkReady(line) }
            assertEquals("UNSUPPORTED", error.reason)
            assertFalse(error.clipboardMayHaveChanged)
        }
    }

    @Test fun `startup failures do not claim the clipboard was changed`() {
        for (reason in listOf("CLIPBOARD_UNAVAILABLE", "CLIPBOARD_API_UNAVAILABLE", "USER_UNAVAILABLE", "UNSUPPORTED_USER", "INPUT_UNAVAILABLE", "UNSUPPORTED_IDENTITY", "APP_OPS_UNAVAILABLE", "WRITE_PERMISSION_DENIED")) {
            val error = assertThrows(TvTextPasteException::class.java) {
                TvTextPasteProtocol.checkReady("ERROR $reason 0")
            }
            assertEquals("UNSUPPORTED", error.reason)
            assertFalse(error.clipboardMayHaveChanged)
        }
    }

    @Test fun `write and injection failures preserve conservative mutation information`() {
        val write = failure("ERROR CLIPBOARD_WRITE_FAILED 1")
        assertEquals("WRITE_FAILED", write.reason)
        assertTrue(write.clipboardMayHaveChanged)
        val paste = failure("ERROR PASTE_UNCONFIRMED 1")
        assertEquals("PASTE_UNCONFIRMED", paste.reason)
        assertTrue(paste.clipboardMayHaveChanged)
        val changedUser = failure("ERROR USER_CHANGED 1")
        assertEquals("PASTE_UNCONFIRMED", changedUser.reason)
        assertTrue(changedUser.clipboardMayHaveChanged)
        val unexpected = failure("ERROR INTERNAL_ERROR 1")
        assertEquals("TRANSPORT_UNCONFIRMED", unexpected.reason)
        assertTrue(unexpected.clipboardMayHaveChanged)
        val denied = failure("ERROR WRITE_PERMISSION_DENIED 1")
        assertEquals("WRITE_FAILED", denied.reason)
        assertTrue(denied.clipboardMayHaveChanged)
        val unavailable = failure("ERROR APP_OPS_UNAVAILABLE 1")
        assertEquals("TRANSPORT_UNCONFIRMED", unavailable.reason)
        assertTrue(unavailable.clipboardMayHaveChanged)
    }

    @Test fun `known invalid requests can fail before any clipboard operation`() {
        for (line in listOf("ERROR BAD_REQUEST 0", "ERROR TEXT_INVALID 0")) {
            val error = failure(line)
            assertEquals("BAD_REQUEST", error.reason)
            assertFalse(error.clipboardMayHaveChanged)
        }
    }

    @Test fun `unknown truncated and malformed results are unconfirmed without echoing payload`() {
        for (line in listOf(null, "", "PASTE_REQUESTED extra", "ERROR", "ERROR unknown 0", "ERROR SECRET_CONTENT 0", "ERROR BAD_REQUEST 2", "中文秘密")) {
            val error = assertThrows(TvTextPasteException::class.java) { TvTextPasteProtocol.checkResult(line) }
            assertEquals("TRANSPORT_UNCONFIRMED", error.reason)
            assertTrue(error.clipboardMayHaveChanged)
            assertEquals("TV text paste: TRANSPORT_UNCONFIRMED", error.message)
        }
    }

    private fun badRequest(value: String) {
        val error = assertThrows(TvTextPasteException::class.java) { TvTextPasteProtocol.request(value) }
        assertEquals("BAD_REQUEST", error.reason)
        assertFalse(error.clipboardMayHaveChanged)
        assertEquals("TV text paste: BAD_REQUEST", error.message)
    }

    private fun failure(line: String): TvTextPasteException =
        assertThrows(TvTextPasteException::class.java) { TvTextPasteProtocol.checkResult(line) }
}
