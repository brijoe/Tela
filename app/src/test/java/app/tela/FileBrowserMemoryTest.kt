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
}
