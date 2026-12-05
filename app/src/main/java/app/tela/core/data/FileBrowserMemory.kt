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

/** Process-local TV and directory LRUs, independent of connection generation. */
internal class FileBrowserMemory {
    private class DeviceMemory {
        val directories = LinkedHashMap<String, FileBrowserSnapshot>(9, .75f, true)
        var activeDirectory: String? = null
        var entryCount: Int = 0
    }

    // Insertion order is refreshed explicitly on cache hits and saves. A miss or
    // invalidation must not keep an otherwise unused TV alive indefinitely.
    private val devices = LinkedHashMap<String, DeviceMemory>(4)

    @Synchronized
    fun restore(deviceId: String): FileBrowserSnapshot? {
        val device = devices[deviceId] ?: return null
        val key = device.activeDirectory ?: return null
        val snapshot = device.directories[key] ?: return null
        touchDevice(deviceId, device)
        return snapshot.detached()
    }

    /** Read cached display state only; this does not select a new active path. */
    @Synchronized
    fun restoreDirectory(deviceId: String, path: String): FileBrowserSnapshot? {
        val key = TvFilePaths.canonicalAlias(path)
        val device = devices[deviceId] ?: return null
        val snapshot = device.directories[key] ?: return null
        touchDevice(deviceId, device)
        return snapshot.detached()
    }

    @Synchronized
    fun save(deviceId: String, snapshot: FileBrowserSnapshot) {
        require(deviceId.isNotBlank())
        require(snapshot.scrollIndex >= 0 && snapshot.scrollOffset >= 0)
        val retained = snapshot.detached()
        require(retained.directory.entries.size <= MAX_ENTRIES_PER_SNAPSHOT && retained.roots.isNotEmpty())
        val key = TvFilePaths.canonicalAlias(retained.directory.path)
        val device = devices[deviceId] ?: DeviceMemory()
        val previous = device.directories.put(key, retained)
        device.entryCount += retained.directory.entries.size - (previous?.directory?.entries?.size ?: 0)
        device.activeDirectory = key
        while (device.directories.size > MAX_DIRECTORIES_PER_DEVICE || device.entryCount > MAX_ENTRIES_PER_DEVICE) {
            val oldest = device.directories.entries.first()
            device.entryCount -= oldest.value.directory.entries.size
            device.directories.remove(oldest.key)
        }
        // A single snapshot is smaller than the TV budget, so the newest save
        // cannot be evicted while trimming older directory snapshots.
        touchDevice(deviceId, device)
        while (devices.size > MAX_DEVICES) devices.remove(devices.keys.first())
    }

    /** Invalidate display snapshots without restoring another active directory. */
    @Synchronized
    fun invalidateDirectory(deviceId: String, path: String, descendants: Boolean = false) {
        val key = TvFilePaths.canonicalAlias(path)
        val device = devices[deviceId] ?: return
        val iterator = device.directories.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key == key || descendants && entry.key.startsWith("$key/")) {
                device.entryCount -= entry.value.directory.entries.size
                if (device.activeDirectory == entry.key) device.activeDirectory = null
                iterator.remove()
            }
        }
        if (device.directories.isEmpty()) devices.remove(deviceId)
    }

    @Synchronized
    fun forget(deviceId: String) { devices.remove(deviceId) }

    private fun touchDevice(deviceId: String, device: DeviceMemory) {
        devices.remove(deviceId)
        devices[deviceId] = device
    }

    private fun FileBrowserSnapshot.detached(): FileBrowserSnapshot = copy(
        roots = ArrayList(roots),
        directory = directory.copy(entries = ArrayList(directory.entries)),
    )

    companion object {
        const val MAX_DEVICES = 3
        const val MAX_DIRECTORIES_PER_DEVICE = 8
        const val MAX_ENTRIES_PER_DEVICE = 6000
        const val MAX_ENTRIES_PER_SNAPSHOT = 3000
    }
}
