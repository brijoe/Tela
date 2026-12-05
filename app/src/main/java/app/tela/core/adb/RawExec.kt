package app.tela.core.adb

internal fun rawExecService(command: List<String>): String {
    require(command.isNotEmpty() && command.first().isNotBlank()) { "Executable is required" }
    require(command.none { '\u0000' in it }) { "Command contains a null byte" }
    return "exec:" + command.joinToString(" ") { argument ->
        "'" + argument.replace("'", "'\\''") + "'"
    }
}
