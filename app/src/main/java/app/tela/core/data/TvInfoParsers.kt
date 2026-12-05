package app.tela.core.data

internal data class MemoryCapacity(val totalBytes: Long?, val availableBytes: Long?)
internal data class StorageCapacity(val totalBytes: Long, val availableBytes: Long)
internal data class OutputDisplay(val width: Int?, val height: Int?, val refreshHz: Double?)

internal object TvInfoParsers {
    fun properties(text: String): Map<String, String> = text.lineSequence().mapNotNull { line ->
        Regex("^\\[([^]]+)]: \\[(.*)]$").matchEntire(line.trim())?.let { it.groupValues[1] to it.groupValues[2] }
    }.toMap()

    fun present(value: String?): String? = value?.trim()?.takeIf {
        it.isNotEmpty() && it.lowercase() !in setOf("unknown", "null", "n/a", "none", "undefined")
    }

    fun memory(text: String): MemoryCapacity {
        fun bytes(name: String): Long? {
            val match = Regex("(?m)^${name}:\\s*(\\d+)\\s+kB\\s*$").find(text) ?: return null
            return match.groupValues[1].toLongOrNull()?.takeIf { it <= Long.MAX_VALUE / 1024 }?.times(1024)
        }
        val total = bytes("MemTotal")?.takeIf { it > 0 }
        val available = bytes("MemAvailable")?.takeIf { it >= 0 && (total == null || it <= total) }
        return MemoryCapacity(total, available)
    }

    fun storage(text: String): StorageCapacity? {
        val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
        val header = lines.firstOrNull { it.contains("Available", true) || it.contains("Avail", true) } ?: return null
        val multiplier = when {
            header.contains("1K-blocks", true) || header.contains("1024-blocks", true) -> 1024L
            header.contains("512-blocks", true) -> 512L
            else -> return null
        }
        for (line in lines.dropWhile { it != header }.drop(1)) {
            val columns = line.trim().split(Regex("\\s+"))
            val percent = columns.indexOfFirst { it.matches(Regex("\\d+%")) }
            if (percent < 3) continue
            val total = columns.getOrNull(percent - 3)?.toLongOrNull() ?: continue
            val available = columns.getOrNull(percent - 1)?.toLongOrNull() ?: continue
            if (total <= 0 || total > Long.MAX_VALUE / multiplier || available !in 0..total) continue
            return StorageCapacity(total * multiplier, available * multiplier)
        }
        return null
    }

    fun cores(text: String): Int? {
        val set = mutableSetOf<Int>()
        for (segment in text.trim().split(',')) {
            val limits = segment.trim().split('-')
            val first = limits.firstOrNull()?.toIntOrNull() ?: return null
            val last = if (limits.size == 1) first else limits.getOrNull(1)?.toIntOrNull() ?: return null
            if (limits.size > 2 || first < 0 || last < first || last > 1023) return null
            set.addAll(first..last)
        }
        return set.size.takeIf { it > 0 }
    }

    fun display(text: String): OutputDisplay {
        val lines = text.lineSequence().toList()
        fun primary(line: String): Boolean = line.contains("displayId 0") ||
            (line.contains("uniqueId \"local:0\"") && !Regex("displayId [1-9]").containsMatchIn(line))
        val selected = lines.firstOrNull { it.contains("mOverrideDisplayInfo=DisplayInfo{") && primary(it) }
            ?: lines.firstOrNull { it.contains("mBaseDisplayInfo=DisplayInfo{") && primary(it) }
            ?: lines.firstOrNull { it.contains("DisplayInfo{") && primary(it) }
        if (selected != null) {
            val size = Regex("\\breal (\\d+) x (\\d+)").find(selected)
            val explicitRefresh = Regex("\\brefreshRate[= ]+(\\d+(?:\\.\\d+)?)").find(selected)?.groupValues?.get(1)?.toDoubleOrNull()
            val activeMode = Regex("\\bmode (\\d+)\\b").find(selected)?.groupValues?.get(1)
            val modeRefresh = if (activeMode == null) null else Regex("\\{id=(\\d+),\\s*width=\\d+,\\s*height=\\d+,\\s*fps=(\\d+(?:\\.\\d+)?)")
                .findAll(selected).firstOrNull { it.groupValues[1] == activeMode }?.groupValues?.get(2)?.toDoubleOrNull()
            return validDisplay(size?.groupValues?.get(1)?.toIntOrNull(), size?.groupValues?.get(2)?.toIntOrNull(), explicitRefresh ?: modeRefresh)
        }
        val override = Regex("Override size:\\s*(\\d+)x(\\d+)").find(text)
        return validDisplay(override?.groupValues?.get(1)?.toIntOrNull(), override?.groupValues?.get(2)?.toIntOrNull(), null)
    }

    private fun validDisplay(width: Int?, height: Int?, refresh: Double?): OutputDisplay = OutputDisplay(
        width?.takeIf { it in 1..32768 && height != null && height in 1..32768 },
        height?.takeIf { it in 1..32768 && width != null && width in 1..32768 },
        refresh?.takeIf { it.isFinite() && it in 1.0..1000.0 },
    )

    fun ipv4(text: String): List<String> = Regex("\\binet\\s+((?:\\d{1,3}\\.){3}\\d{1,3})/\\d+").findAll(text)
        .map { it.groupValues[1] }.filter { address ->
            val octets = address.split('.').mapNotNull { it.toIntOrNull() }
            octets.size == 4 && octets.all { it in 0..255 } && octets[0] != 127 && address != "0.0.0.0"
        }.distinct().toList()

    fun networkTransport(text: String): String? {
        val default = Regex("Active default network:\\s*(\\d+)").find(text)?.groupValues?.get(1) ?: return null
        val block = text.split("NetworkAgentInfo").firstOrNull { candidate ->
            candidate.contains("network{$default}") ||
                Regex("\\bnetId[=: ]+$default\\b").containsMatchIn(candidate)
        } ?: return null
        return when {
            Regex("Transports:\\s*WIFI\\b", RegexOption.IGNORE_CASE).containsMatchIn(block) -> "wifi"
            Regex("Transports:\\s*ETHERNET\\b", RegexOption.IGNORE_CASE).containsMatchIn(block) -> "ethernet"
            else -> null
        }
    }
}
