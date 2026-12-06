package app.tela.core.data

import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.util.Base64

internal class TvTextPasteException(
    val reason: String,
    val clipboardMayHaveChanged: Boolean,
    cause: Throwable? = null,
) : IllegalStateException("TV text paste: $reason", cause)

/** Payload stays on stdin; responses are fixed codes and never include submitted text. */
internal object TvTextPasteProtocol {
    const val READY = "TELA_TEXT_READY 1"
    const val ACK = "PASTE_REQUESTED"
    const val MAX_TEXT_CHARS = 1024
    const val MAX_UTF8_BYTES = 4096
    const val MAX_RESPONSE_BYTES = 128L
    private val failure = Regex("ERROR ([A-Z_]{1,48}) ([01])")
    private val unsupported = setOf(
        "UNSUPPORTED_IDENTITY", "CLIPBOARD_UNAVAILABLE", "CLIPBOARD_API_UNAVAILABLE",
        "USER_UNAVAILABLE", "UNSUPPORTED_USER", "INPUT_UNAVAILABLE",
    )

    fun request(value: String): String {
        if (value.isEmpty() || value.length > MAX_TEXT_CHARS) badRequest()
        val encoded = try {
            Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(value))
        } catch (error: Exception) {
            throw TvTextPasteException("BAD_REQUEST", false)
        }
        if (encoded.remaining() > MAX_UTF8_BYTES) badRequest()
        var nonBlank = false
        var offset = 0
        while (offset < value.length) {
            val point = Character.codePointAt(value, offset)
            if (Character.isISOControl(point) || point == 0x2028 || point == 0x2029) badRequest()
            if (!Character.isWhitespace(point) && !Character.isSpaceChar(point)) nonBlank = true
            offset += Character.charCount(point)
        }
        if (!nonBlank) badRequest()
        val bytes = ByteArray(encoded.remaining())
        encoded.get(bytes)
        return "paste ${Base64.getEncoder().encodeToString(bytes)}\n"
    }

    fun checkReady(line: String?) {
        if (line == READY) return
        val parsed = parseFailure(line)
        throw TvTextPasteException(parsed?.first ?: "UNSUPPORTED", false)
    }

    fun checkResult(line: String?) {
        if (line == ACK) return
        val parsed = parseFailure(line)
        if (parsed == null) throw TvTextPasteException("TRANSPORT_UNCONFIRMED", true)
        throw TvTextPasteException(parsed.first, parsed.second)
    }

    private fun parseFailure(line: String?): Pair<String, Boolean>? {
        val match = line?.let(failure::matchEntire) ?: return null
        val raw = match.groupValues[1]
        val changed = match.groupValues[2] == "1"
        val reason = when {
            raw == "BAD_REQUEST" || raw == "TEXT_INVALID" -> "BAD_REQUEST"
            raw == "CLIPBOARD_WRITE_FAILED" -> "WRITE_FAILED"
            raw == "PASTE_UNCONFIRMED" -> "PASTE_UNCONFIRMED"
            raw == "USER_CHANGED" -> if (changed) "PASTE_UNCONFIRMED" else "UNSUPPORTED"
            raw == "WRITE_PERMISSION_DENIED" -> if (changed) "WRITE_FAILED" else "UNSUPPORTED"
            raw == "APP_OPS_UNAVAILABLE" -> if (changed) "TRANSPORT_UNCONFIRMED" else "UNSUPPORTED"
            raw == "INTERNAL_ERROR" -> if (changed) "TRANSPORT_UNCONFIRMED" else "UNSUPPORTED"
            raw in unsupported -> "UNSUPPORTED"
            else -> return null
        }
        return reason to changed
    }

    private fun badRequest(): Nothing = throw TvTextPasteException("BAD_REQUEST", false)
}
