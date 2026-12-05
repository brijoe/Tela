package app.tela

import app.tela.core.data.TvFileEntry
import app.tela.feature.files.fileBreadcrumbs
import app.tela.feature.files.fileDirectoryAfterRemoval
import app.tela.feature.files.filePathInTree
import org.junit.Assert.*
import org.junit.Test

class FilePresentationTest {
    @Test fun `shared root never exposes raw user zero as label`() {
        val crumbs = fileBreadcrumbs("/storage/emulated/0/Download", listOf("/storage/emulated/0"), "共享存储")
        assertEquals(listOf("共享存储", "Download"), crumbs.map { it.label })
        assertEquals(listOf("/storage/emulated/0", "/storage/emulated/0/Download"), crumbs.map { it.path })
    }
    @Test fun `USB roots retain identifiable volume label`() {
        val crumbs = fileBreadcrumbs("/storage/1234-ABCD/Movies", listOf("/storage/1234-ABCD"), "Storage")
        assertEquals(listOf("1234-ABCD", "Movies"), crumbs.map { it.label })
    }
    @Test fun `unrelated path creates no misleading navigation`() {
        assertTrue(fileBreadcrumbs("/data/data", listOf("/storage/emulated/0"), "Storage").isEmpty())
    }
    @Test fun `root itself produces one friendly crumb`() {
        val crumbs = fileBreadcrumbs("/storage/emulated/0", listOf("/storage/emulated/0"), "Storage")
        assertEquals(1, crumbs.size)
        assertEquals("Storage", crumbs.single().label)
    }

    @Test fun `tree membership includes the exact directory and nested descendants`() {
        assertTrue(filePathInTree("/sdcard/Movies", "/sdcard/Movies"))
        assertTrue(filePathInTree("/sdcard/Movies/Season1/Episode", "/sdcard/Movies"))
        assertTrue(filePathInTree("/sdcard/Movies/", "/sdcard/Movies/"))
    }

    @Test fun `tree membership canonicalizes shared storage aliases in both directions`() {
        assertTrue(filePathInTree("/sdcard/Movies", "/storage/emulated/0/Movies"))
        assertTrue(filePathInTree("/storage/emulated/0/Movies/Season1", "/sdcard/Movies"))
        assertTrue(filePathInTree("/sdcard/Movies/Season1", "/storage/emulated/0/Movies/"))
    }

    @Test fun `tree membership rejects adjacent prefixes parents and other volumes`() {
        assertFalse(filePathInTree("/sdcard/Movies2", "/sdcard/Movies"))
        assertFalse(filePathInTree("/storage/emulated/0/Movies-old/Season1", "/sdcard/Movies"))
        assertFalse(filePathInTree("/sdcard", "/sdcard/Movies"))
        assertFalse(filePathInTree("/storage/1234-ABCD/Movies", "/sdcard/Movies"))
    }

    @Test fun `removing the current directory returns the captured parent unchanged`() {
        val removed = TvFileEntry("Movies", "/sdcard/Movies", true, 0, 0, true, true)
        assertEquals("/sdcard", fileDirectoryAfterRemoval("/sdcard/Movies", removed, "/sdcard"))
        assertEquals("/storage/emulated/0", fileDirectoryAfterRemoval("/storage/emulated/0/Movies", removed, "/storage/emulated/0"))
    }

    @Test fun `removing an ancestor redirects its current subtree using aliases`() {
        val removed = TvFileEntry("Movies", "/storage/emulated/0/Movies", true, 0, 0, true, true)
        assertEquals("/sdcard", fileDirectoryAfterRemoval("/sdcard/Movies/Season1/Episode", removed, "/sdcard"))
        assertEquals("/storage/emulated/0", fileDirectoryAfterRemoval("/storage/emulated/0/Movies/Season1", removed, "/storage/emulated/0"))
    }

    @Test fun `removing a neighboring directory never redirects the current one`() {
        val removed = TvFileEntry("Movies", "/sdcard/Movies", true, 0, 0, true, true)
        assertNull(fileDirectoryAfterRemoval("/sdcard/Movies2", removed, "/sdcard"))
        assertNull(fileDirectoryAfterRemoval("/storage/emulated/0/Movies-old/Season1", removed, "/sdcard"))
        assertNull(fileDirectoryAfterRemoval("/sdcard/Download", removed, "/sdcard"))
    }

    @Test fun `removing a regular file never redirects even an equal or prefixed path`() {
        val removed = TvFileEntry("movie.mp4", "/sdcard/Movies/movie.mp4", false, 12, 0, true, true)
        assertNull(fileDirectoryAfterRemoval(removed.path, removed, "/sdcard/Movies"))
        assertNull(fileDirectoryAfterRemoval("${removed.path}/child", removed, "/sdcard/Movies"))
        assertNull(fileDirectoryAfterRemoval("/sdcard/Movies", removed, "/sdcard/Movies"))
    }

    @Test fun `an absent current path is outside any removal tree`() {
        val removed = TvFileEntry("Movies", "/sdcard/Movies", true, 0, 0, true, true)
        assertFalse(filePathInTree(null, removed.path))
        assertNull(fileDirectoryAfterRemoval(null, removed, "/sdcard"))
    }
}
