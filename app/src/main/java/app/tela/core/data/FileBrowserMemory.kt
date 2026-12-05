package app.tela.core.data

/** Display-only browser state. Never stores a binding, Uri, pending mutation or error details. */
internal data class FileBrowserSnapshot(
    val roots: List<TvFileEntry>,
    val directory: TvDirectory,
    val downloadsPath: String?,
    val attemptedPath: String,
    val scrollIndex: Int = 0,
    val scrollOffset: Int = 0,
)

/** Process-local LRU keyed by stable TV identity, independent of connection generation. */
internal class FileBrowserMemory {
    private val snapshots = LinkedHashMap<String, FileBrowserSnapshot>(4, .75f, true)

    @Synchronized
    fun restore(deviceId: String): FileBrowserSnapshot? = snapshots[deviceId]?.detached()

    @Synchronized
    fun save(deviceId: String, snapshot: FileBrowserSnapshot) {
        require(deviceId.isNotBlank())
        require(snapshot.scrollIndex >= 0 && snapshot.scrollOffset >= 0)
        require(snapshot.directory.entries.size <= 3000 && snapshot.roots.isNotEmpty())
        snapshots[deviceId] = snapshot.detached()
        while (snapshots.size > MAX_DEVICES) snapshots.remove(snapshots.keys.first())
    }

    @Synchronized
    fun forget(deviceId: String) { snapshots.remove(deviceId) }

    private fun FileBrowserSnapshot.detached(): FileBrowserSnapshot = copy(
        roots = roots.toList(),
        directory = directory.copy(entries = directory.entries.toList()),
    )

    companion object { const val MAX_DEVICES = 3 }
}
