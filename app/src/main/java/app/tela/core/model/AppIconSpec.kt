package app.tela.core.model

internal object AppIconSpec {
    const val PIXELS = 256
    const val MAX_BYTES = 512 * 1024
    fun cacheName(packageName: String, version: Long, updated: Long): String {
        require(packageName.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*")))
        require(version >= 0 && updated >= 0)
        return "$packageName-$version-$updated-${PIXELS}px.png"
    }
}
