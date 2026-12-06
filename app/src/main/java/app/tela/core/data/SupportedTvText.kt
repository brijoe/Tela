package app.tela.core.data

/** Validate single-line Unicode without trimming, normalization or surrogate replacement. */
internal fun supportedTvText(value: String): Boolean {
    if (value.isBlank() || value.length > 1024) return false
    var index = 0
    while (index < value.length) {
        val character = value[index]
        when {
            Character.isHighSurrogate(character) -> {
                if (index + 1 >= value.length || !Character.isLowSurrogate(value[index + 1])) return false
                index += 2
            }
            Character.isLowSurrogate(character) -> return false
            Character.isISOControl(character) || character == '\u2028' || character == '\u2029' -> return false
            else -> index++
        }
    }
    return true
}

internal fun validateTvPaste(value: String, clipboardConsent: Boolean = false) {
    require(supportedTvText(value)) { "Text must be valid single-line Unicode and at most 1024 UTF-16 units" }
    require(clipboardConsent) { "Text input requires consent to replace the TV clipboard" }
}
