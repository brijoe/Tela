package app.tela

import app.tela.core.data.TvFilePaths
import app.tela.core.data.TvFileEntry
import org.junit.Assert.*
import org.junit.Test

class TvFilesPathTest {
    @Test fun `allows only Android shared aliases and USB volume namespaces`() {
        assertEquals("/storage/emulated/0/Download", TvFilePaths.path("/storage/emulated/0/Download"))
        assertEquals("/storage/ABCD-1234/Movies", TvFilePaths.path("/storage/ABCD-1234/Movies"))
        assertEquals(TvFilePaths.shared + "/Download", TvFilePaths.path(TvFilePaths.shared + "/Download"))
        for (path in listOf("/data/local/tmp", "/system", "/storage", "/storage/self/primary", "/storage/ABCD-1234other", "/storage/emulated/1", "relative/file")) {
            assertTrue(path, runCatching { TvFilePaths.path(path) }.isFailure)
        }
    }

    @Test fun `rejects traversal controls and newline based command injection`() {
        for (suffix in listOf("/../private", "/./file", "/a\u0000b", "/a\nb", "/a\rb", "/a\tb")) {
            assertTrue(suffix, runCatching { TvFilePaths.path(TvFilePaths.shared + suffix) }.isFailure)
        }
        assertTrue(runCatching { TvFilePaths.path(TvFilePaths.shared + "/" + "x".repeat(4096)) }.isFailure)
    }

    @Test fun `filename accepts unicode spaces and quotes without allowing path components`() {
        for (name in listOf("电影 2026.mp4", "it's here.txt", "quote\".txt", "semi;colon.txt", "emoji 📺.png")) {
            assertEquals(name, TvFilePaths.name(name))
        }
        for (name in listOf("", " ", ".", "..", "a/b", "a\\b", "bad\nname", ".tela-upload-user.part", "x".repeat(256))) {
            assertTrue(name, runCatching { TvFilePaths.name(name) }.isFailure)
        }
    }

    @Test fun `rejects private external application data even within shared storage`() {
        for (suffix in listOf("/Android/data", "/Android/data/app/cache", "/Android/obb/game")) {
            assertTrue(runCatching { TvFilePaths.path(TvFilePaths.shared + suffix) }.isFailure)
            assertTrue(runCatching { TvFilePaths.path("/storage/ABCD-1234" + suffix) }.isFailure)
        }
    }

    @Test fun `child path never permits a filename to escape its folder`() {
        assertEquals("/storage/emulated/0/Download/视频.mp4", TvFilePaths.child("/storage/emulated/0/Download", "视频.mp4"))
        assertTrue(runCatching { TvFilePaths.child(TvFilePaths.shared, "../system") }.isFailure)
    }

    @Test fun `parent stops at the actual authorized storage root`() {
        val root = "/storage/emulated/0"
        assertNull(TvFilePaths.parent(root, listOf(root)))
        assertEquals(root, TvFilePaths.parent("$root/Download", listOf(root)))
        assertEquals("$root/Movies", TvFilePaths.parent("$root/Movies/Subtitles", listOf(root)))
        assertNull(TvFilePaths.parent("/storage/ABCD-1234", listOf(root)))
    }

    @Test fun `storage roots are exact not arbitrary folders`() {
        assertTrue(TvFilePaths.isStorageRoot(TvFilePaths.shared))
        assertTrue(TvFilePaths.isStorageRoot("/storage/emulated/0"))
        assertTrue(TvFilePaths.isStorageRoot("/storage/ABCD-1234"))
        assertFalse(TvFilePaths.isStorageRoot("/storage/emulated/0/Download"))
        assertFalse(TvFilePaths.isStorageRoot("/storage/ABCD-1234/Movies"))
    }

    @Test fun `ambiguous duplicate separators and backslashes are rejected`() {
        assertTrue(runCatching { TvFilePaths.path(TvFilePaths.shared + "//Download") }.isFailure)
        assertTrue(runCatching { TvFilePaths.path(TvFilePaths.shared + "/a\\b") }.isFailure)
    }

    private fun snapshot() = TvFileEntry("movie.mp4", "/storage/emulated/0/Download/movie.mp4", false, 120L, 567L, true, true)

    @Test fun `download accepts exactly the selected snapshot including shared alias`() {
        val expected = snapshot()
        TvFilePaths.requireSameFile(expected, expected)
        TvFilePaths.requireSameFile(expected.copy(path = TvFilePaths.shared + "/Download/movie.mp4"), expected)
    }

    @Test fun `download rejects changed size time type path or name before writing destination`() {
        val original = snapshot()
        for (changed in listOf(
            original.copy(size = 121L), original.copy(modified = 568L), original.copy(directory = true),
            original.copy(path = "/storage/emulated/0/Elsewhere/movie.mp4"), original.copy(name = "other.mp4"),
        )) assertTrue(changed.toString(), runCatching { TvFilePaths.requireSameFile(original, changed) }.isFailure)
    }

    @Test fun `keep both never overwrites and preserves extension`() {
        assertEquals("movie (2).mp4", TvFilePaths.availableName("movie.mp4", setOf("movie.mp4", "movie (1).mp4")))
        assertEquals("README (1)", TvFilePaths.availableName("README", setOf("README")))
        assertEquals("new.txt", TvFilePaths.availableName("new.txt", emptySet()))
        val longName = "x".repeat(250) + ".png"
        val result = TvFilePaths.availableName(longName, setOf(longName))
        assertTrue(result.length <= 255)
        assertTrue(result.endsWith(" (1).png"))
    }
}
