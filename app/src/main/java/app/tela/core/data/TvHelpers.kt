package app.tela.core.data

import android.content.Context
import android.graphics.BitmapFactory
import android.util.AtomicFile
import app.tela.core.adb.TvSession
import app.tela.core.adb.rawExecService
import app.tela.core.model.ConnState
import app.tela.core.model.AppIconSpec
import app.tela.core.model.TvApp
import app.tela.core.model.TvDevice
import dadb.Dadb
import dadb.SyncResult
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal enum class HelperPhase { IDLE, PREPARING, READING_APPS, READY, FAILED }
internal data class HelperPreparation(val phase: HelperPhase = HelperPhase.IDLE, val error: String? = null)
internal data class AppCatalog(
    val deviceId: String? = null,
    val apps: List<TvApp> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

internal class TvHelpers(private val context: Context, private val session: TvSession) {
    private val installer = app.tela.core.adb.HelperInstaller(context)
    private val refreshLock = Mutex()
    private val keyLock = Mutex()
    private data class KeyChannel(val binding: app.tela.core.adb.TvBinding, val connection: Dadb, val stream: dadb.AdbStream)
    @Volatile private var keyChannel: KeyChannel? = null
    private val _preparation = MutableStateFlow(HelperPreparation())
    val preparation = _preparation.asStateFlow()
    private val _catalog = MutableStateFlow(AppCatalog())
    val catalog = _catalog.asStateFlow()

    fun observe(scope: CoroutineScope) {
        scope.launch {
            session.state.map { state ->
                if (state is ConnState.Connected) runCatching { session.binding() }.getOrNull() else null
            }.distinctUntilChangedBy { it?.key }.collectLatest { binding ->
                withContext(Dispatchers.IO) {
                    if (session.state.value is ConnState.Idle) cleanupPreparedFiles()
                    closeKeys()
                }
                if (binding == null) {
                    _preparation.value = HelperPreparation()
                    _catalog.value = AppCatalog()
                    return@collectLatest
                }
                val device = binding.device
                _catalog.value = AppCatalog(deviceKey(device), loading = true)
                withContext(Dispatchers.IO) {
                    val cached = runCatching { readCached(device) }.getOrDefault(emptyList())
                    if (session.matches(binding)) _catalog.value = AppCatalog(deviceKey(device), cached, loading = cached.isEmpty())
                }
                refreshApps(force = false)
            }
        }
    }

    suspend fun ensureVideo(transport: Dadb): String = installer.ensure(transport, app.tela.core.adb.HelperArtifacts.VIDEO)

    suspend fun ensureFiles(transport: Dadb): String = installer.ensure(transport, app.tela.core.adb.HelperArtifacts.FILES)

    /** One isolated request; never shares or restarts the persistent key channel. */
    suspend fun pasteText(value: String, binding: app.tela.core.adb.TvBinding) = withContext(Dispatchers.IO) {
        val request = TvTextPasteProtocol.request(value)
        var transport: Dadb? = null
        var stream: dadb.AdbStream? = null
        var requestStarted = false
        try {
            if (!session.matches(binding)) throw TvTextPasteException("TARGET_CHANGED", false)
            val connection = session.openBound(binding)
            transport = connection
            val remote = installer.ensure(connection, app.tela.core.adb.HelperArtifacts.TEXT)
            currentCoroutineContext().ensureActive()
            if (!session.matches(binding)) throw TvTextPasteException("TARGET_CHANGED", false)
            val channel = connection.open(rawExecService(listOf(
                "env", "CLASSPATH=$remote", "app_process", "/", "TelaTextHelper",
            )))
            stream = channel
            TvTextPasteProtocol.checkReady(channel.source.readUtf8LineStrict(TvTextPasteProtocol.MAX_RESPONSE_BYTES))
            currentCoroutineContext().ensureActive()
            if (!session.matches(binding)) throw TvTextPasteException("TARGET_CHANGED", false)
            // A failed/partial write can still reach the helper; do not replay it.
            requestStarted = true
            channel.sink.writeUtf8(request).flush()
            TvTextPasteProtocol.checkResult(channel.source.readUtf8LineStrict(TvTextPasteProtocol.MAX_RESPONSE_BYTES))
            if (!session.matches(binding)) throw TvTextPasteException("TARGET_CHANGED", true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: TvTextPasteException) {
            throw error
        } catch (error: Exception) {
            throw TvTextPasteException(
                if (requestStarted) "TRANSPORT_UNCONFIRMED" else "UNSUPPORTED",
                requestStarted,
                error,
            )
        } finally {
            withContext(NonCancellable) {
                runCatching { stream?.close() }
                runCatching { transport?.close() }
            }
        }
    }

    suspend fun refreshApps(force: Boolean = true) = refreshLock.withLock {
        val binding = runCatching { session.binding() }.getOrNull() ?: return@withLock
        val device = binding.device
        val existing = _catalog.value.takeIf { it.deviceId == deviceKey(device) }?.apps.orEmpty()
        val reuseCatalog = !force && existing.isNotEmpty()
        _preparation.value = HelperPreparation(HelperPhase.PREPARING)
        _catalog.value = AppCatalog(deviceKey(device), existing, loading = !reuseCatalog)
        withContext(Dispatchers.IO) {
            var transport: Dadb? = null
            var keyWarning: String? = null
            try {
                transport = session.openBound(binding)
                val helper = run {
                    try {
                        val keys = installer.ensure(transport, app.tela.core.adb.HelperArtifacts.KEYS)
                        if (keyChannel == null) startKeys(keys, binding)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { keyWarning = failure.message ?: failure.javaClass.simpleName }
                    installer.ensure(transport, app.tela.core.adb.HelperArtifacts.VIDEO)
                    installer.ensure(transport, app.tela.core.adb.HelperArtifacts.FILES)
                    installer.ensure(transport, app.tela.core.adb.HelperArtifacts.APPS)
                }
                currentCoroutineContext().ensureActive()
                if (!session.matches(binding)) return@withContext
                if (reuseCatalog) {
                    _catalog.value = AppCatalog(deviceKey(device), existing)
                    _preparation.value = HelperPreparation(HelperPhase.READY, keyWarning)
                    return@withContext
                }
                _preparation.value = HelperPreparation(HelperPhase.READING_APPS)
                val metadata = fetchReport(transport, helper, "metadata", device)
                if (!session.matches(binding)) return@withContext
                _catalog.value = AppCatalog(deviceKey(device), metadata, loading = true)
                val icons = fetchReport(transport, helper, "icons", device)
                currentCoroutineContext().ensureActive()
                if (session.matches(binding)) {
                    _catalog.value = AppCatalog(deviceKey(device), icons)
                    _preparation.value = HelperPreparation(HelperPhase.READY, keyWarning)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (session.matches(binding)) {
                    val detail = error.message ?: error.javaClass.simpleName
                    _catalog.value = _catalog.value.copy(loading = false, error = detail)
                    _preparation.value = HelperPreparation(HelperPhase.FAILED, detail)
                }
            } finally {
                withContext(NonCancellable) { runCatching { transport?.close() } }
            }
        }
    }

    /** Restore only the key transport after an idle control socket repair; never reload the catalog. */
    suspend fun reconnectInput(binding: app.tela.core.adb.TvBinding) {
        withContext(Dispatchers.IO) {
            var verification: Dadb? = null
            try {
                if (!session.matches(binding)) return@withContext
                verification = session.openBound(binding)
                val helper = installer.ensure(verification, app.tela.core.adb.HelperArtifacts.KEYS)
                keyLock.withLock {
                    if (!session.matches(binding)) return@withLock
                    closeKeys()
                    startKeys(helper, binding)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (session.matches(binding) && _preparation.value.phase == HelperPhase.READY) {
                    _preparation.value = _preparation.value.copy(error = failure.message ?: failure.javaClass.simpleName)
                }
            } finally {
                runCatching { verification?.close() }
            }
        }
    }

    suspend fun sendKey(code: Int, binding: app.tela.core.adb.TvBinding): Boolean = keyLock.withLock {
        withContext(Dispatchers.IO) {
            val channel = keyChannel ?: return@withContext false
            if (channel.binding.key != binding.key || !session.matches(binding)) return@withContext false
            try {
                channel.stream.sink.writeUtf8("key $code\n").flush()
                check(channel.stream.source.readUtf8LineStrict() == "OK") { "TV rejected remote key" }
                true
            } catch (error: Exception) {
                if (keyChannel === channel) keyChannel = null
                runCatching { channel.connection.close() }
                throw error
            }
        }
    }

    private fun startKeys(remote: String, binding: app.tela.core.adb.TvBinding) {
        val connection = session.openBound(binding)
        try {
            val stream = connection.open(rawExecService(listOf("env", "CLASSPATH=$remote", "app_process", "/", "TelaKeyHelper")))
            check(stream.source.readUtf8LineStrict() == "TELA_KEYS_READY 1") { "TV fast key helper did not start" }
            check(session.matches(binding)) { "TV changed during key helper startup" }
            keyChannel = KeyChannel(binding, connection, stream)
        } catch (error: Throwable) {
            connection.close()
            throw error
        }
    }

    private fun cleanupPreparedFiles() {
        val connection = keyChannel?.connection ?: return
        val paths = app.tela.core.adb.HelperArtifacts.all.map { it.remotePath }
        runCatching { connection.shell("rm -f " + paths.joinToString(" ") { "'$it'" }) }
    }

    private fun closeKeys() {
        val channel = keyChannel
        keyChannel = null
        runCatching { channel?.connection?.close() }
    }

    private suspend fun fetchReport(transport: Dadb, helper: String, mode: String, device: TvDevice): List<TvApp> {
        val token = UUID.randomUUID().toString().replace("-", "")
        val remote = "/data/local/tmp/tela-catalog-$token.zip"
        val local = File(context.cacheDir, "tela-catalog-$token.zip")
        try {
            val command = rawExecService(listOf("env", "CLASSPATH=$helper", "app_process", "/", "TelaAppHelper", remote, mode))
            val result = transport.open(command).use { it.source.readUtf8() }
            check(result.contains("TELA_OK")) { "TV application helper failed: ${result.takeLast(500)}" }
            currentCoroutineContext().ensureActive()
            check(transport.pull(local, remote) is SyncResult.Success) { "Could not read TV applications" }
            check(local.length() in 1..(24L * 1024 * 1024)) { "TV catalog exceeds size limit" }
            val directory = cacheDirectory(device)
            val report: String
            ZipFile(local).use { archive ->
                val manifest = checkNotNull(archive.getEntry("report.json")) { "Missing application catalog" }
                report = archive.getInputStream(manifest).use { input ->
                    val bytes = input.readBounded(2 * 1024 * 1024)
                    check(bytes.size <= 2 * 1024 * 1024) { "Application catalog too large" }
                    bytes.toString(Charsets.UTF_8)
                }
                val json = JSONObject(report)
                check(json.getInt("protocol") == 1 && json.optInt("iconSize") == AppIconSpec.PIXELS) { "Unsupported TV helper icon format" }
                val apps = json.getJSONArray("applications")
                check(apps.length() <= 4096) { "Too many applications" }
                for (index in 0 until apps.length()) {
                    currentCoroutineContext().ensureActive()
                    val item = apps.getJSONObject(index)
                    val packageName = safePackage(item.getString("packageName"))
                    if (!item.has("icon")) continue
                    val entry = archive.getEntry("icons/$packageName.png") ?: continue
                    val payload = archive.getInputStream(entry).use { it.readBounded(AppIconSpec.MAX_BYTES) }
                    if (payload.size > AppIconSpec.MAX_BYTES) continue
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(payload, 0, payload.size, bounds)
                    if (bounds.outWidth != AppIconSpec.PIXELS || bounds.outHeight != AppIconSpec.PIXELS) continue
                    atomicWrite(iconFile(directory, item), payload)
                }
            }
            atomicWrite(File(directory, "catalog.json"), report.toByteArray())
            return parseReport(report, directory)
        } finally {
            withContext(NonCancellable) { runCatching { transport.shell("rm -f '$remote'") } }
            local.delete()
        }
    }

    private fun readCached(device: TvDevice): List<TvApp> {
        val directory = cacheDirectory(device)
        val file = File(directory, "catalog.json")
        return if (file.isFile && file.length() <= 2 * 1024 * 1024) parseReport(file.readText(), directory) else emptyList()
    }

    private fun parseReport(report: String, directory: File): List<TvApp> {
        val json = JSONObject(report)
        check(json.getInt("protocol") == 1 && json.optInt("iconSize") == AppIconSpec.PIXELS)
        val array = json.getJSONArray("applications")
        check(array.length() <= 4096)
        return (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val packageName = safePackage(item.getString("packageName"))
            val label = item.optString("label").ifBlank { packageName }
            TvApp(
                packageName, label, AppLabels.initialOf(label), AppLabels.colorFor(packageName),
                system = item.optBoolean("system"),
                iconPath = iconFile(directory, item).takeIf { it.isFile }?.absolutePath,
                launchActivity = item.optString("launchActivity").takeUnless { it.isBlank() || it == "null" },
            )
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
    }

    private fun cacheDirectory(device: TvDevice): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(deviceKey(device).toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(context.cacheDir, "tv-apps-v2-${AppIconSpec.PIXELS}/$hash").apply { mkdirs() }
    }

    private fun iconFile(directory: File, item: JSONObject): File {
        val packageName = safePackage(item.getString("packageName"))
        val version = item.optLong("versionCode").coerceAtLeast(0)
        val updated = item.optLong("lastUpdateTime").coerceAtLeast(0)
        return File(directory, AppIconSpec.cacheName(packageName, version, updated))
    }

    private fun deviceKey(device: TvDevice) = device.id

    private fun safePackage(value: String): String {
        require(value.length <= 255 && value.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*"))) { "Invalid package name" }
        return value
    }

    private fun atomicWrite(file: File, bytes: ByteArray) {
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try {
            output.write(bytes)
            atomic.finishWrite(output)
        } catch (error: Throwable) {
            atomic.failWrite(output)
            throw error
        }
    }

}
