package app.tela.core.adb

import java.io.File
import java.security.MessageDigest
import java.util.UUID

internal data class HelperArtifact(val name: String, val file: File, val sha256: String) {
    init {
        require(name.matches(Regex("[a-z0-9-]+")))
        require(sha256.matches(Regex("[a-f0-9]{64}")))
    }
    val remotePath: String get() = "/data/local/tmp/tela-$name-$sha256.jar"
}

internal interface HelperRemote {
    fun hash(path: String): String?
    fun upload(file: File, path: String)
    fun promote(temporary: String, destination: String)
    fun remove(path: String)
}

internal class HelperDeployer(private val remote: HelperRemote) {
    fun ensure(artifact: HelperArtifact): String {
        check(fileSha256(artifact.file) == artifact.sha256) { "Local helper integrity check failed" }
        if (remote.hash(artifact.remotePath) == artifact.sha256) return artifact.remotePath
        val temporary = artifact.remotePath + "." + UUID.randomUUID().toString() + ".part"
        try {
            remote.upload(artifact.file, temporary)
            check(remote.hash(temporary) == artifact.sha256) { "TV helper integrity check failed" }
            remote.promote(temporary, artifact.remotePath)
        } finally {
            remote.remove(temporary)
        }
        return artifact.remotePath
    }
}

internal fun fileSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(8192)
        while (true) {
            val size = input.read(buffer)
            if (size < 0) break
            digest.update(buffer, 0, size)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
