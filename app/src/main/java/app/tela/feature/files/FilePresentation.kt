package app.tela.feature.files

internal data class FileCrumb(val path: String, val label: String)

internal fun fileBreadcrumbs(path: String, roots: List<String>, sharedLabel: String): List<FileCrumb> {
    val root = roots.filter { path == it || path.startsWith("$it/") }.maxByOrNull { it.length } ?: return emptyList()
    val rootLabel = if (root == "/storage/emulated/0" || root == "/" + "sdcard") sharedLabel else root.substringAfterLast('/')
    val result = mutableListOf(FileCrumb(root, rootLabel))
    var accumulated = root
    for (part in path.removePrefix(root).split('/').filter { it.isNotBlank() }) {
        accumulated += "/$part"
        result += FileCrumb(accumulated, part)
    }
    return result
}
