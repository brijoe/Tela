package app.tela.core.adb

import java.security.MessageDigest

internal fun tvIdentity(serial: String?, host: String, port: Int): String {
    val value = serial?.trim().orEmpty()
    val usable = value.length in 4..256 && value.lowercase() !in setOf("unknown", "null", "none") &&
        value.any { it != '0' && it != '-' && it != ':' }
    if (!usable) return "$host:$port"
    val hash = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    return "tv-$hash"
}

internal fun quotedShell(value: String): String {
    require('\u0000' !in value) { "Null byte in shell argument" }
    return "'" + value.replace("'", "'\\''") + "'"
}
