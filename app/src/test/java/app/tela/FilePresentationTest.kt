package app.tela

import app.tela.feature.files.fileBreadcrumbs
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
}
