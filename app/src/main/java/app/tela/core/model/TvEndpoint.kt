package app.tela.core.model

internal data class TvEndpoint(val host: String, val port: Int) {
    companion object {
        fun parse(value: String, defaultPort: Int = 5555): TvEndpoint? {
            val text = value.trim()
            if (text.isEmpty() || text.length > 300 || text.any { it.isWhitespace() || it.isISOControl() }) return null
            val host: String
            val portText: String?
            if (text.startsWith("[")) {
                val end = text.indexOf(']')
                if (end < 2) return null
                host = text.substring(1, end)
                if (!host.contains(':') || host.any { it !in "0123456789abcdefABCDEF:." }) return null
                val suffix = text.substring(end + 1)
                if (suffix.isNotEmpty() && !suffix.startsWith(':')) return null
                portText = if (suffix.isEmpty()) null else suffix.substring(1)
            } else {
                if (text.count { it == ':' } > 1) return null
                host = text.substringBefore(':')
                portText = if (':' in text) text.substringAfter(':') else null
                if (!host.matches(Regex("[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?"))) return null
                if (host.all { it.isDigit() || it == '.' }) {
                    val octets = host.split('.')
                    if (octets.size != 4 || octets.any { it.isEmpty() || it.length > 3 || (it.toIntOrNull() ?: -1) !in 0..255 }) return null
                }
            }
            val port = if (portText == null) defaultPort else portText.toIntOrNull() ?: return null
            if (port !in 1..65535) return null
            return TvEndpoint(host, port)
        }
    }
}
