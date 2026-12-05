package app.tela

import app.tela.core.adb.HelperArtifact
import app.tela.core.adb.HelperDeployer
import app.tela.core.adb.HelperRemote
import app.tela.core.adb.fileSha256
import app.tela.core.data.readBounded
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class HelperDeployerTest {
    @get:Rule val temporary = TemporaryFolder()

    private class Remote : HelperRemote {
        val files = mutableMapOf<String, String>()
        var uploads = 0
        var corruptUpload = false
        override fun hash(path: String) = files[path]
        override fun upload(file: File, path: String) {
            uploads++
            files[path] = if (corruptUpload) "corrupt" else fileSha256(file)
        }
        override fun promote(temporary: String, destination: String) { files[destination] = files.remove(temporary)!! }
        override fun remove(path: String) { files.remove(path) }
    }

    private fun artifact(): HelperArtifact {
        val file = temporary.newFile().apply { writeText("test helper") }
        return HelperArtifact("apps-v1", file, fileSha256(file))
    }

    @Test fun `matching remote version skips upload`() {
        val artifact = artifact()
        val remote = Remote().apply { files[artifact.remotePath] = artifact.sha256 }
        assertEquals(artifact.remotePath, HelperDeployer(remote).ensure(artifact))
        assertEquals(0, remote.uploads)
    }

    @Test fun `first connection uploads once and reconnect reuses verified file`() {
        val artifact = artifact()
        val remote = Remote()
        val deployer = HelperDeployer(remote)
        deployer.ensure(artifact)
        deployer.ensure(artifact)
        assertEquals(1, remote.uploads)
        assertEquals(mapOf(artifact.remotePath to artifact.sha256), remote.files)
    }

    @Test fun `corrupt remote content is repaired`() {
        val artifact = artifact()
        val remote = Remote().apply { files[artifact.remotePath] = "corrupt" }
        HelperDeployer(remote).ensure(artifact)
        assertEquals(artifact.sha256, remote.files[artifact.remotePath])
        assertEquals(1, remote.uploads)
    }

    @Test fun `failed upload is never promoted and partial file is cleaned`() {
        val artifact = artifact()
        val remote = Remote().apply { corruptUpload = true }
        assertTrue(runCatching { HelperDeployer(remote).ensure(artifact) }.isFailure)
        assertTrue(remote.files.isEmpty())
    }

    @Test fun `tampered bundled artifact is rejected before upload`() {
        val artifact = artifact()
        artifact.file.writeText("modified")
        val remote = Remote()
        assertTrue(runCatching { HelperDeployer(remote).ensure(artifact) }.isFailure)
        assertEquals(0, remote.uploads)
    }

    @Test fun `remote name cannot escape managed namespace`() {
        val file = temporary.newFile()
        assertTrue(runCatching { HelperArtifact("../other", file, "a".repeat(64)) }.isFailure)
    }

    @Test fun `bounded catalog reader accepts exact limit and rejects overflow`() {
        assertArrayEquals(byteArrayOf(1, 2), ByteArrayInputStream(byteArrayOf(1, 2)).readBounded(2))
        assertTrue(runCatching { ByteArrayInputStream(byteArrayOf(1, 2, 3)).readBounded(2) }.isFailure)
    }
}
