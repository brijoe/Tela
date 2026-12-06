package app.tela.core.adb

import android.content.Context
import app.tela.core.data.FileHelperSpec
import dadb.Dadb
import dadb.SyncResult
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class ArtifactSpec(val name: String, val asset: String, val sha256: String) {
    val remotePath: String get() = "/data/local/tmp/tela-$name-$sha256.jar"
}

internal object HelperArtifacts {
    val KEYS = ArtifactSpec("keys-v1", "tela-key-helper-v1.jar", "3c274c807ecb34df8a2282e2485d085b60d64e0a8f368d0f985a44deda382004")
    val VIDEO = ArtifactSpec("video-v5-0-1", "scrcpy-server-v5.0.1.jar", "764eb6f79811d5211fe9df341120882ba9994c7a61b897d7bf3fb662e53bc536")
    val APPS = ArtifactSpec("apps-v2", "tela-app-helper-v2.jar", "e7c1353f81760cdfea41b5a526ebceccd348fb35cd857a07a929f346f58ebb5f")
    val FILES = ArtifactSpec(FileHelperSpec.NAME, FileHelperSpec.ASSET, FileHelperSpec.SHA256)
    val TEXT = ArtifactSpec("text-v1", "tela-text-helper-v1.jar", "b8f67579e4d8338e38540ef60fbc0ceb58cc008ad7d622440e275b25a024b304")
    val all = listOf(KEYS, VIDEO, APPS, FILES, TEXT)
}

/** Content-addressed helper deployment; no UI or application catalog responsibilities. */
internal class HelperInstaller(private val context: Context) {
    private val lock = Mutex()

    suspend fun ensure(connection: Dadb, spec: ArtifactSpec): String = lock.withLock {
        withContext(Dispatchers.IO) {
            val file = File(context.cacheDir, spec.asset)
            if (!file.isFile || fileSha256(file) != spec.sha256) {
                context.assets.open(spec.asset).use { input -> file.outputStream().use { input.copyTo(it) } }
            }
            HelperDeployer(object : HelperRemote {
                override fun hash(path: String): String? {
                    val result = connection.shell("sha256sum ${quotedShell(path)} 2>/dev/null")
                    return if (result.exitCode == 0) result.output.trim().substringBefore(' ') else null
                }
                override fun upload(file: File, path: String) {
                    check(connection.push(file, path, 420, System.currentTimeMillis() / 1000) is SyncResult.Success) {
                        "Could not upload TV helper"
                    }
                }
                override fun promote(temporary: String, destination: String) {
                    val result = connection.shell("mv ${quotedShell(temporary)} ${quotedShell(destination)}")
                    check(result.exitCode == 0) { result.allOutput.takeLast(500) }
                }
                override fun remove(path: String) { runCatching { connection.shell("rm -f ${quotedShell(path)}") } }
            }).ensure(HelperArtifact(spec.name, file, spec.sha256))
        }
    }
}
