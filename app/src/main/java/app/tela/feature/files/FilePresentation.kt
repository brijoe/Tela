package app.tela.feature.files

import app.tela.core.data.TvFileEntry
import app.tela.core.data.TvFilePaths

/** Match a cached/visible directory using shared-storage aliases and path boundaries. */
internal fun filePathInTree(path: String?, root: String): Boolean {
    val candidate = path?.let(TvFilePaths::canonicalAlias) ?: return false
    val canonicalRoot = TvFilePaths.canonicalAlias(root)
    return candidate == canonicalRoot || candidate.startsWith("$canonicalRoot/")
}

/** A directory deletion can invalidate the current location; retain the captured parent alias. */
internal fun fileDirectoryAfterRemoval(currentPath: String?, removed: TvFileEntry, parentPath: String): String? =
    parentPath.takeIf { removed.directory && filePathInTree(currentPath, removed.path) }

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
