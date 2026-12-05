package app.tela

import app.tela.core.data.FileBrowserMemory
import app.tela.core.data.FileBrowserSnapshot
import app.tela.core.data.TvDirectory
import app.tela.core.data.TvFileEntry
import org.junit.Assert.*
import org.junit.Test

class FileBrowserMemoryTest {
    private fun snapshot(path: String = "/storage/emulated/0/Download", index: Int = 2): FileBrowserSnapshot {
        val root = TvFileEntry("0", "/storage/emulated/0", true, 0, 0, true, true)
        val file = TvFileEntry("movie.mp4", "$path/movie.mp4", false, 120, 50, true, true)
        return FileBrowserSnapshot(listOf(root), TvDirectory(path, listOf(file), true), path, path, index, 17)
    }

    private fun snapshotWithEntries(path: String, count: Int, index: Int = 0): FileBrowserSnapshot {
        val saved = snapshot(path, index)
        val template = saved.directory.entries.single()
        return saved.copy(directory = saved.directory.copy(entries = List(count) { number ->
            template.copy(name = "file-$number", path = "$path/file-$number")
        }))
    }

    @Test fun `same stable TV identity restores directory and scroll across new connections`() {
        val memory = FileBrowserMemory()
        val saved = snapshot()
        memory.save("tv-stable-a", saved)
        assertEquals(saved, memory.restore("tv-stable-a"))
        assertNotSame(saved, memory.restore("tv-stable-a"))
        assertEquals(2, memory.restore("tv-stable-a")!!.scrollIndex)
        assertEquals(17, memory.restore("tv-stable-a")!!.scrollOffset)
    }

    @Test fun `another TV never receives previous TV directory`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshot())
        assertNull(memory.restore("tv-b"))
        val second = snapshot("/storage/emulated/0/Movies", 0)
        memory.save("tv-b", second)
        assertEquals("/storage/emulated/0/Download", memory.restore("tv-a")!!.directory.path)
        assertEquals("/storage/emulated/0/Movies", memory.restore("tv-b")!!.directory.path)
    }

    @Test fun `LRU keeps at most three TVs and restore marks most recently used`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshot())
        memory.save("tv-b", snapshot())
        memory.save("tv-c", snapshot())
        assertNotNull(memory.restore("tv-a"))
        memory.save("tv-d", snapshot())
        assertNull(memory.restore("tv-b"))
        assertNotNull(memory.restore("tv-a"))
        assertNotNull(memory.restore("tv-c"))
        assertNotNull(memory.restore("tv-d"))
    }

    @Test fun `saving existing TV replaces its snapshot without evicting other TVs`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshot())
        memory.save("tv-b", snapshot())
        memory.save("tv-c", snapshot())
        val replacement = snapshot("/storage/emulated/0/Movies", 4)
        memory.save("tv-a", replacement)
        assertEquals(replacement, memory.restore("tv-a"))
        assertNotNull(memory.restore("tv-b"))
        assertNotNull(memory.restore("tv-c"))
    }

    @Test fun `copying lists prevents callers mutating retained snapshots`() {
        val memory = FileBrowserMemory()
        val source = snapshot()
        val roots = source.roots.toMutableList()
        val entries = source.directory.entries.toMutableList()
        memory.save("tv-a", source.copy(roots = roots, directory = source.directory.copy(entries = entries)))
        roots.clear()
        entries.clear()
        assertEquals(1, memory.restore("tv-a")!!.roots.size)
        assertEquals(1, memory.restore("tv-a")!!.directory.entries.size)
        val exposed = memory.restore("tv-a")!!
        assertNotSame(exposed.roots, memory.restore("tv-a")!!.roots)
        assertNotSame(exposed.directory.entries, memory.restore("tv-a")!!.directory.entries)
    }

    @Test fun `forget invalidates only intended TV`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshot())
        memory.save("tv-b", snapshot())
        memory.forget("tv-a")
        assertNull(memory.restore("tv-a"))
        assertNotNull(memory.restore("tv-b"))
    }

    @Test fun `new process memory is empty and never implies disk persistence`() {
        val first = FileBrowserMemory()
        first.save("tv-a", snapshot())
        assertNull(FileBrowserMemory().restore("tv-a"))
    }

    @Test fun `snapshot schema contains only display metadata and scroll`() {
        val fields = FileBrowserSnapshot::class.java.declaredFields.map { it.name }.filterNot { it.startsWith("$") }.toSet()
        assertEquals(setOf("roots", "directory", "downloadsPath", "attemptedPath", "scrollIndex", "scrollOffset"), fields)
    }

    @Test fun `invalid display scroll and empty identity are rejected`() {
        val memory = FileBrowserMemory()
        assertTrue(runCatching { memory.save("", snapshot()) }.isFailure)
        assertTrue(runCatching { memory.save("tv-a", snapshot().copy(scrollIndex = -1)) }.isFailure)
        assertTrue(runCatching { memory.save("tv-a", snapshot().copy(scrollOffset = -1)) }.isFailure)
    }

    @Test fun `parent and child retain independent scroll without selecting a cache lookup`() {
        val memory = FileBrowserMemory()
        val parent = snapshot("/storage/emulated/0/Movies", 12).copy(scrollOffset = 91)
        val child = snapshot("/storage/emulated/0/Movies/Season1", 3).copy(scrollOffset = 24)
        memory.save("tv-a", parent)
        memory.save("tv-a", child)

        assertEquals(parent, memory.restoreDirectory("tv-a", parent.directory.path))
        assertEquals(child, memory.restore("tv-a"))
        assertEquals(child, memory.restoreDirectory("tv-a", child.directory.path))
        memory.save("tv-a", parent.copy(scrollIndex = 17, scrollOffset = 35))
        assertEquals(17, memory.restore("tv-a")!!.scrollIndex)
        assertEquals(35, memory.restore("tv-a")!!.scrollOffset)
        assertEquals(child, memory.restoreDirectory("tv-a", child.directory.path))
        assertEquals(parent.directory.path, memory.restore("tv-a")!!.directory.path)
    }

    @Test fun `directory aliases share a key while snapshots retain their display paths`() {
        val memory = FileBrowserMemory()
        val shared = snapshot("/sdcard/Download", 5)
        memory.save("tv-a", shared)
        assertEquals(shared, memory.restoreDirectory("tv-a", "/storage/emulated/0/Download/"))
        val canonical = snapshot("/storage/emulated/0/Download", 9)
        memory.save("tv-a", canonical)
        assertEquals(canonical, memory.restoreDirectory("tv-a", "/sdcard/Download"))
        assertEquals(canonical, memory.restore("tv-a"))
    }

    @Test fun `saving an alias replacement consumes only one directory slot`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshot("/sdcard/Download"))
        repeat(7) { memory.save("tv-a", snapshot("/sdcard/folder-$it")) }
        memory.save("tv-a", snapshot("/storage/emulated/0/Download", 11))
        repeat(7) { assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/folder-$it")) }
        assertEquals(11, memory.restoreDirectory("tv-a", "/sdcard/Download")!!.scrollIndex)
    }

    @Test fun `directory LRU retains eight folders and cache hits refresh recency`() {
        val memory = FileBrowserMemory()
        repeat(8) { memory.save("tv-a", snapshot("/sdcard/folder-$it")) }
        assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/folder-0"))
        assertEquals("/sdcard/folder-7", memory.restore("tv-a")!!.directory.path)
        memory.save("tv-a", snapshot("/sdcard/folder-8"))
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/folder-1"))
        assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/folder-0"))
        for (number in 2..8) assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/folder-$number"))
        assertEquals("/sdcard/folder-8", memory.restore("tv-a")!!.directory.path)
    }

    @Test fun `restoring the active snapshot also refreshes its directory LRU`() {
        val memory = FileBrowserMemory()
        repeat(8) { memory.save("tv-a", snapshot("/sdcard/folder-$it")) }
        repeat(7) { assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/folder-$it")) }
        assertEquals("/sdcard/folder-7", memory.restore("tv-a")!!.directory.path)
        memory.save("tv-a", snapshot("/sdcard/folder-8"))
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/folder-0"))
        assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/folder-7"))
    }

    @Test fun `empty directory snapshots remain subject to the directory count bound`() {
        val memory = FileBrowserMemory()
        repeat(9) { memory.save("tv-a", snapshotWithEntries("/sdcard/folder-$it", 0)) }
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/folder-0"))
        for (number in 1..8) assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/folder-$number"))
        assertEquals("/sdcard/folder-8", memory.restore("tv-a")!!.directory.path)
    }

    @Test fun `directory cache hits refresh TV LRU without changing active folder`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshot("/sdcard/parent"))
        memory.save("tv-a", snapshot("/sdcard/parent/child", 8))
        memory.save("tv-b", snapshot())
        memory.save("tv-c", snapshot())
        assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/parent"))
        memory.save("tv-d", snapshot())
        assertNull(memory.restore("tv-b"))
        assertEquals("/sdcard/parent/child", memory.restore("tv-a")!!.directory.path)
        assertNotNull(memory.restore("tv-c"))
        assertNotNull(memory.restore("tv-d"))
    }

    @Test fun `directory cache misses do not refresh TV recency or change active folder`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshot())
        memory.save("tv-b", snapshot())
        memory.save("tv-c", snapshot())
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/not-cached"))
        memory.save("tv-d", snapshot())
        assertNull(memory.restore("tv-a"))
        assertNotNull(memory.restore("tv-b"))
    }

    @Test fun `entry budget evicts old folders and keeps the latest full snapshot`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshotWithEntries("/sdcard/first", 3000))
        memory.save("tv-a", snapshotWithEntries("/sdcard/second", 3000))
        assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/first"))
        assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/second"))
        memory.save("tv-a", snapshotWithEntries("/sdcard/latest", 3000, 27))
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/first"))
        assertEquals(3000, memory.restoreDirectory("tv-a", "/sdcard/second")!!.directory.entries.size)
        assertEquals(3000, memory.restore("tv-a")!!.directory.entries.size)
        assertEquals(27, memory.restore("tv-a")!!.scrollIndex)
        assertEquals("/sdcard/latest", memory.restore("tv-a")!!.directory.path)
    }

    @Test fun `entry budget can evict multiple old folders in one save`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshotWithEntries("/sdcard/first", 2000))
        memory.save("tv-a", snapshotWithEntries("/sdcard/second", 2000))
        memory.save("tv-a", snapshotWithEntries("/sdcard/third", 2000))
        memory.save("tv-a", snapshotWithEntries("/sdcard/latest", 3000))
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/first"))
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/second"))
        assertEquals(2000, memory.restoreDirectory("tv-a", "/sdcard/third")!!.directory.entries.size)
        assertEquals(3000, memory.restore("tv-a")!!.directory.entries.size)
    }

    @Test fun `replacing a folder updates rather than accumulates its entry budget`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshotWithEntries("/sdcard/first", 3000))
        memory.save("tv-a", snapshotWithEntries("/sdcard/second", 3000))
        memory.save("tv-a", snapshotWithEntries("/storage/emulated/0/first", 1000))
        memory.save("tv-a", snapshotWithEntries("/sdcard/third", 2000))
        assertEquals(3000, memory.restoreDirectory("tv-a", "/sdcard/second")!!.directory.entries.size)
        assertEquals(1000, memory.restoreDirectory("tv-a", "/sdcard/first")!!.directory.entries.size)
        assertEquals(2000, memory.restoreDirectory("tv-a", "/sdcard/third")!!.directory.entries.size)
    }

    @Test fun `directory and entry budgets are isolated between TVs`() {
        val memory = FileBrowserMemory()
        for (device in listOf("tv-a", "tv-b")) {
            memory.save(device, snapshotWithEntries("/sdcard/first", 3000))
            memory.save(device, snapshotWithEntries("/sdcard/second", 3000))
        }
        memory.save("tv-a", snapshotWithEntries("/sdcard/third", 3000))
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/first"))
        assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/second"))
        assertNotNull(memory.restoreDirectory("tv-b", "/sdcard/first"))
        assertNotNull(memory.restoreDirectory("tv-b", "/sdcard/second"))
    }

    @Test fun `default invalidation removes only the target not its descendants`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshot("/sdcard/Movies"))
        val child = snapshot("/sdcard/Movies/Season1", 6)
        memory.save("tv-a", child)
        memory.invalidateDirectory("tv-a", "/storage/emulated/0/Movies/")
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/Movies"))
        assertEquals(child, memory.restoreDirectory("tv-a", "/sdcard/Movies/Season1"))
        assertEquals(child, memory.restore("tv-a"))
    }

    @Test fun `subtree invalidation respects aliases device boundaries and adjacent prefixes`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshot("/sdcard/Movies"))
        memory.save("tv-a", snapshot("/storage/emulated/0/Movies/Season1"))
        memory.save("tv-a", snapshot("/sdcard/Movies2"))
        memory.save("tv-a", snapshot("/sdcard"))
        val deepest = snapshot("/sdcard/Movies/Season1/Episode", 9)
        memory.save("tv-a", deepest)
        memory.save("tv-b", deepest)
        memory.invalidateDirectory("tv-a", "/storage/emulated/0/Movies", descendants = true)
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/Movies"))
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/Movies/Season1"))
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/Movies/Season1/Episode"))
        assertNull(memory.restore("tv-a"))
        assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/Movies2"))
        assertNotNull(memory.restoreDirectory("tv-a", "/storage/emulated/0"))
        assertNull(memory.restore("tv-a"))
        assertEquals(deepest, memory.restore("tv-b"))
    }

    @Test fun `invalidating active folder never chooses another retained folder`() {
        val memory = FileBrowserMemory()
        val retained = snapshot("/sdcard/retained", 13)
        memory.save("tv-a", retained)
        memory.save("tv-a", snapshot("/sdcard/active"))
        memory.invalidateDirectory("tv-a", "/storage/emulated/0/active")
        assertNull(memory.restore("tv-a"))
        assertEquals(retained, memory.restoreDirectory("tv-a", "/sdcard/retained"))
        assertNull(memory.restore("tv-a"))
        memory.save("tv-a", retained)
        assertEquals(retained, memory.restore("tv-a"))
    }

    @Test fun `invalidation releases entries from the TV budget`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshotWithEntries("/sdcard/first", 3000))
        memory.save("tv-a", snapshotWithEntries("/sdcard/second", 3000))
        memory.invalidateDirectory("tv-a", "/sdcard/first")
        memory.save("tv-a", snapshotWithEntries("/sdcard/third", 3000))
        assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/second"))
        assertNotNull(memory.restoreDirectory("tv-a", "/sdcard/third"))
    }

    @Test fun `forget clears every directory only on the intended TV`() {
        val memory = FileBrowserMemory()
        memory.save("tv-a", snapshot("/sdcard/parent"))
        memory.save("tv-a", snapshot("/sdcard/parent/child"))
        memory.save("tv-b", snapshot("/sdcard/parent"))
        memory.forget("tv-a")
        assertNull(memory.restore("tv-a"))
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/parent"))
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/parent/child"))
        assertNotNull(memory.restore("tv-b"))
    }

    @Test fun `directory restore detaches lists from the cache and other directories`() {
        val memory = FileBrowserMemory()
        val parent = snapshot("/sdcard/parent")
        val roots = parent.roots.toMutableList()
        val entries = parent.directory.entries.toMutableList()
        memory.save("tv-a", parent.copy(roots = roots, directory = parent.directory.copy(entries = entries)))
        memory.save("tv-a", snapshot("/sdcard/parent/child"))
        roots.clear()
        entries.clear()
        val exposed = memory.restoreDirectory("tv-a", "/storage/emulated/0/parent")!!
        (exposed.roots as MutableList<TvFileEntry>).clear()
        (exposed.directory.entries as MutableList<TvFileEntry>).clear()
        val retained = memory.restoreDirectory("tv-a", "/sdcard/parent")!!
        assertEquals(1, retained.roots.size)
        assertEquals(1, retained.directory.entries.size)
        assertNotSame(exposed, retained)
        assertNotSame(exposed.directory, retained.directory)
        assertEquals(1, memory.restoreDirectory("tv-a", "/sdcard/parent/child")!!.directory.entries.size)
    }

    @Test fun `invalid saves leave existing active directory and cache intact`() {
        val memory = FileBrowserMemory()
        val original = snapshot("/sdcard/valid", 7)
        memory.save("tv-a", original)
        assertTrue(runCatching { memory.save("tv-a", snapshotWithEntries("/sdcard/too-large", 3001)) }.isFailure)
        assertTrue(runCatching { memory.save("tv-a", snapshot("/sdcard/invalid").copy(roots = emptyList())) }.isFailure)
        assertTrue(runCatching { memory.save("tv-a", snapshot("/sdcard/invalid").copy(scrollIndex = -1)) }.isFailure)
        assertTrue(runCatching { memory.save("tv-a", snapshot("/sdcard/invalid").copy(scrollOffset = -1)) }.isFailure)
        assertEquals(original, memory.restore("tv-a"))
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/too-large"))
        assertNull(memory.restoreDirectory("tv-a", "/sdcard/invalid"))
    }
}
