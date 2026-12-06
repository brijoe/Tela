package app.tela

import app.tela.core.data.supportedTvText
import app.tela.core.data.validateTvPaste
import org.junit.Assert.*
import org.junit.Test

class UnicodeTvTextRouteTest {
    private val emoji = "\uD83D\uDE00"

    @Test fun `Chinese mixed text and emoji use the same paste validation as ASCII`() {
        for (value in listOf("中文输入", "user+邮箱@example.com", "中文 123 +._-@", emoji, "你好 $emoji")) {
            assertTrue(supportedTvText(value))
            validateTvPaste(value, clipboardConsent = true)
        }
    }

    @Test fun `every text including ASCII email needs explicit clipboard consent for each request`() {
        val printableAscii = (0x20..0x7E).map { it.toChar() }.joinToString("")
        for (value in listOf("user+tag@example.com", "hello", "%s%%s", printableAscii, "中文", "café", emoji, "English 和 中文")) {
            assertThrows(IllegalArgumentException::class.java) { validateTvPaste(value) }
            assertThrows(IllegalArgumentException::class.java) { validateTvPaste(value, clipboardConsent = false) }
            validateTvPaste(value, clipboardConsent = true)
            // Consent is not remembered or inferred from a previous successful validation.
            assertThrows(IllegalArgumentException::class.java) { validateTvPaste(value) }
        }
    }

    @Test fun `valid surrogate pairs and Unicode composition sequences remain accepted`() {
        for (value in listOf(emoji, "\uD83D\uDC69\u200D\uD83D\uDCBB", "e\u0301", "中文，。", "中'文; \$(id) %s $emoji")) {
            assertTrue(supportedTvText(value))
            validateTvPaste(value, clipboardConsent = true)
        }
    }

    @Test fun `isolated swapped and repeated surrogate halves are rejected`() {
        val invalid = listOf(
            "\uD83D", "\uDE00", "a\uD83Db", "a\uDE00b",
            "\uDE00\uD83D", "\uD83D\uD83D", "\uDE00\uDE00",
            "\uD83D" + emoji, emoji + "\uDE00", "\uD83D \uDE00",
        )
        invalid.forEach { value ->
            assertFalse(supportedTvText(value))
            assertThrows(IllegalArgumentException::class.java) { validateTvPaste(value, clipboardConsent = true) }
        }
    }

    @Test fun `all ISO controls including C1 remain forbidden in otherwise valid Unicode`() {
        for (code in (0x00..0x1F) + (0x7F..0x9F)) {
            val value = "中" + code.toChar() + "文"
            assertFalse("Accepted ISO control U+${code.toString(16)}", supportedTvText(value))
            assertThrows(IllegalArgumentException::class.java) { validateTvPaste(value, clipboardConsent = true) }
        }
    }

    @Test fun `Unicode line and paragraph separators cannot pass through clipboard consent`() {
        for (separator in listOf("\r", "\n", "\r\n", "\u2028", "\u2029")) {
            val value = "第一行" + separator + "第二行"
            assertFalse(supportedTvText(value))
            assertThrows(IllegalArgumentException::class.java) { validateTvPaste(value) }
            assertThrows(IllegalArgumentException::class.java) { validateTvPaste(value, clipboardConsent = true) }
        }
    }

    @Test fun `empty and Unicode whitespace only text cannot be sent while surrounding spaces survive`() {
        for (value in listOf("", " ", "\u3000", "\u2003", " \u3000\u2003 ")) {
            assertFalse(supportedTvText(value))
            assertThrows(IllegalArgumentException::class.java) { validateTvPaste(value, clipboardConsent = true) }
        }
        val padded = " \u3000中文\u3000 "
        assertTrue(supportedTvText(padded))
        validateTvPaste(padded, clipboardConsent = true)
    }

    @Test fun `limit counts UTF16 units rather than UTF8 bytes or Unicode code points`() {
        val chinese = "中".repeat(1024)
        assertEquals(1024, chinese.length)
        assertEquals(3072, chinese.toByteArray(Charsets.UTF_8).size)
        assertTrue(supportedTvText(chinese))
        validateTvPaste(chinese, clipboardConsent = true)
        val emojis = emoji.repeat(512)
        assertEquals(1024, emojis.length)
        assertEquals(2048, emojis.toByteArray(Charsets.UTF_8).size)
        assertTrue(supportedTvText(emojis))
        validateTvPaste(emojis, clipboardConsent = true)
        for (value in listOf("中".repeat(1025), emoji.repeat(513), emojis + "a")) {
            assertFalse(supportedTvText(value))
            assertThrows(IllegalArgumentException::class.java) { validateTvPaste(value, clipboardConsent = true) }
        }
    }

    @Test fun `length boundary never accepts a truncated supplementary character`() {
        val exact = "a".repeat(1022) + emoji
        assertEquals(1024, exact.length)
        assertTrue(supportedTvText(exact))
        validateTvPaste(exact, clipboardConsent = true)
        assertFalse(supportedTvText("a".repeat(1023) + "\uD83D"))
        assertFalse(supportedTvText("a".repeat(1023) + emoji))
        assertFalse(supportedTvText("a".repeat(1022) + "\uDE00\uD83D"))
    }

    @Test fun `ASCII maximum is valid and surrounding whitespace counts toward the same limit`() {
        val exact = "a".repeat(1024)
        assertTrue(supportedTvText(exact))
        validateTvPaste(exact, clipboardConsent = true)
        val paddedTooLong = " " + "中".repeat(1023) + " "
        assertEquals(1025, paddedTooLong.length)
        assertFalse(supportedTvText(paddedTooLong))
        assertThrows(IllegalArgumentException::class.java) { validateTvPaste(paddedTooLong, clipboardConsent = true) }
    }
}
