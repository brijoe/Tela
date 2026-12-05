package app.tela.core.data

import android.content.Context
import android.net.Uri
import app.tela.R
import app.tela.core.adb.TvBinding
import app.tela.core.adb.TvSession
import app.tela.core.adb.rawExecService
import dadb.Dadb
import dadb.SyncResult
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.ForwardingSink
import okio.ForwardingSource
import okio.sink
import okio.source
import org.json.JSONObject
import org.json.JSONTokener

internal data class TvFileEntry(
    val name: String, val path: String, val directory: Boolean,
    val size: Long, val modified: Long, val readable: Boolean, val writable: Boolean,
)
internal data class TvDirectory(val path: String, val entries: List<TvFileEntry>, val writable: Boolean)
internal enum class FileConflict { FAIL, KEEP_BOTH, REPLACE }
internal class TvFileConflict : IOException("A file with this name already exists on the TV")

internal object TvFilePaths {
    val shared: String get() = "/" + "sdcard"
    val downloads: String get() = shared + "/Download"
    fun path(value: String): String {
        require(value.length in 1..4096 && value.none { it.isISOControl() }) { "Invalid file path" }
        require('\\' !in value && "//" !in value) { "Ambiguous file path rejected" }
        require(value.split('/').none { it == "." || it == ".." }) { "Path traversal rejected" }
        require(value == shared || value.startsWith("$shared/") || value == "/storage/emulated/0" ||
            value.startsWith("/storage/emulated/0/") || value.matches(Regex("/storage/[a-fA-F0-9]{4}-[a-fA-F0-9]{4}(/.*)?"))) {
            "Only TV shared storage and USB volumes are available"
        }
        require(!value.matches(Regex(".*/Android/(data|obb)(/.*)?"))) { "App-private external storage is not exposed" }
        return value.trimEnd('/').ifEmpty { value }
    }
    fun name(value: String): String {
        require(value.isNotBlank() && value.length <= 255 && value != "." && value != ".." &&
            '/' !in value && '\\' !in value && value.none { it.isISOControl() }) { "Invalid file name" }
        require(!value.startsWith(".tela-upload-")) { "Reserved temporary filename" }
        return value
    }
    fun child(directory: String, filename: String): String = path(path(directory) + "/" + name(filename))
    fun parent(path: String, roots: List<String>): String? {
        val safe = this.path(path)
        if (safe in roots) return null
        val parent = safe.substringBeforeLast('/', "")
        return runCatching { this.path(parent) }.getOrNull()?.takeIf { candidate -> roots.any { candidate == it || candidate.startsWith("$it/") } }
    }
    fun canonicalAlias(value: String): String {
        val safe = path(value)
        return if (safe == shared) "/storage/emulated/0"
        else if (safe.startsWith("$shared/")) "/storage/emulated/0" + safe.removePrefix(shared)
        else safe
    }
    fun isStorageRoot(value: String): Boolean {
        val safe = canonicalAlias(value)
        return safe == "/storage/emulated/0" || safe.matches(Regex("/storage/[a-fA-F0-9]{4}-[a-fA-F0-9]{4}"))
    }
    fun requireSameFile(expected: TvFileEntry, current: TvFileEntry) {
        require(canonicalAlias(expected.path) == canonicalAlias(current.path) && expected.name == current.name &&
            expected.directory == current.directory && expected.size == current.size && expected.modified == current.modified) {
            "TV file changed since it was selected. Refresh the folder and select it again."
        }
    }
    fun availableName(filename: String, occupied: Set<String>): String {
        name(filename)
        if (filename !in occupied) return filename
        val dot = filename.lastIndexOf('.').takeIf { it > 0 } ?: filename.length
        val stem = filename.substring(0, dot)
        val extension = filename.substring(dot)
        for (index in 1..9999) {
            val suffix = " ($index)$extension"
            val candidate = stem.take((255 - suffix.length).coerceAtLeast(1)) + suffix
            if (candidate !in occupied) return name(candidate)
        }
        error("No unused filename available")
    }
}

internal class TvFiles(
    private val context: Context,
    private val session: TvSession,
    private val tasks: DeviceTaskRegistry,
    private val helpers: TvHelpers,
) {
    fun binding(): TvBinding = session.binding()
    fun matches(binding: TvBinding) = session.matches(binding)

    suspend fun roots(binding: TvBinding): List<TvFileEntry> = withTransport(binding) { connection, helper ->
        val data = request(connection, helper, "roots")
        val array = data.getJSONArray("roots")
        require(array.length() <= 32)
        (0 until array.length()).map { index ->
            parseEntry(array.getJSONObject(index)).also {
                require(TvFilePaths.isStorageRoot(it.path) && it.directory && it.readable) { "Invalid storage root returned by TV" }
            }
        }.also { entries -> require(entries.map { TvFilePaths.canonicalAlias(it.path) }.distinct().size == entries.size) { "Duplicate storage roots" } }
    }

    suspend fun list(binding: TvBinding, path: String): TvDirectory = withTransport(binding) { connection, helper ->
        val requested = TvFilePaths.path(path)
        parseDirectory(request(connection, helper, "list", requested)).also {
            require(TvFilePaths.canonicalAlias(it.path) == TvFilePaths.canonicalAlias(requested)) { "TV returned a different directory" }
        }
    }

    suspend fun mkdir(binding: TvBinding, directory: String, name: String) = mutate(binding, context.getString(R.string.files_new_folder)) { connection, helper ->
        request(connection, helper, "mkdir", TvFilePaths.child(directory, name)); Unit
    }

    suspend fun rename(binding: TvBinding, source: TvFileEntry, name: String) = mutate(binding, context.getString(R.string.files_rename)) { connection, helper ->
        require(!source.directory) { "Folder renaming is not supported" }
        val target = TvFilePaths.child(source.path.substringBeforeLast('/'), name)
        TvFilePaths.requireSameFile(source, parseEntry(request(connection, helper, "stat", TvFilePaths.path(source.path))))
        request(connection, helper, "rename", TvFilePaths.path(source.path), target); Unit
    }

    suspend fun remove(binding: TvBinding, file: TvFileEntry) = mutate(binding, context.getString(R.string.files_task_delete, file.name)) { connection, helper ->
        TvFilePaths.requireSameFile(file, parseEntry(request(connection, helper, "stat", TvFilePaths.path(file.path))))
        request(connection, helper, "remove", TvFilePaths.path(file.path)); Unit
    }

    suspend fun upload(binding: TvBinding, directory: String, name: String, uri: Uri, policy: FileConflict) {
        tasks.run(binding, context.getString(R.string.files_task_upload, binding.device.displayName, name)) { progress ->
            val operationContext = currentCoroutineContext()
            withTransport(binding) { connection, helper ->
                val destination = parseDirectory(request(connection, helper, "list", TvFilePaths.path(directory)))
                require(TvFilePaths.canonicalAlias(destination.path) == TvFilePaths.canonicalAlias(directory)) { "TV returned a different upload folder" }
                require(destination.writable) { "TV folder is not writable" }
                val desired = TvFilePaths.name(name)
                val existing = destination.entries.firstOrNull { it.name == desired }
                if (existing != null && policy == FileConflict.FAIL) throw TvFileConflict()
                require(existing?.directory != true) { "A folder has the same name" }
                val actual = if (policy == FileConflict.KEEP_BOTH) TvFilePaths.availableName(desired, destination.entries.map { it.name }.toSet()) else desired
                val target = TvFilePaths.child(destination.path, actual)
                var temporary: String? = null
                try {
                    temporary = TvFilePaths.path(request(connection, helper, "stage", destination.path).getString("path")).also { staged ->
                        require(staged.substringAfterLast('/').matches(Regex("\\.tela-upload-[a-f0-9-]{36}\\.part")) &&
                            TvFilePaths.canonicalAlias(staged.substringBeforeLast('/')) == TvFilePaths.canonicalAlias(destination.path)) {
                            "TV returned an invalid upload staging path"
                        }
                    }
                    val total = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { it >= 0 }
                    val input = checkNotNull(context.contentResolver.openInputStream(uri)) { "Cannot read selected phone file" }
                    var transferred = 0L
                    progress.update(0, total)
                    input.use { source ->
                        val counted = object : ForwardingSource(source.source()) {
                            override fun read(sink: Buffer, byteCount: Long): Long {
                                operationContext.ensureActive()
                                check(session.matches(binding)) { "Selected TV changed" }
                                val read = super.read(sink, byteCount)
                                if (read > 0) { transferred += read; progress.update(transferred, total) }
                                return read
                            }
                        }
                        counted.use { check(connection.push(it, temporary!!, 420, System.currentTimeMillis() / 1000) is SyncResult.Success) { "TV upload failed" } }
                    }
                    operationContext.ensureActive()
                    check(session.matches(binding)) { "Selected TV changed" }
                    request(connection, helper, "promote", checkNotNull(temporary), target, if (policy == FileConflict.REPLACE) "replace" else "new", transferred.toString())
                    progress.update(transferred, transferred)
                    temporary = null
                } finally {
                    temporary?.let { path ->
                        withContext(NonCancellable) { runCatching { request(connection, helper, "remove", path) } }
                    }
                }
            }
        }
    }

    suspend fun download(binding: TvBinding, file: TvFileEntry, destination: Uri) {
        require(!file.directory)
        require(destination.scheme == "content") { "Downloads require a document provider destination" }
        try {
            tasks.run(binding, context.getString(R.string.files_task_download, binding.device.displayName, file.name)) { progress ->
                val operationContext = currentCoroutineContext()
                withTransport(binding) { connection, helper ->
                    val current = parseEntry(request(connection, helper, "stat", TvFilePaths.path(file.path)))
                    TvFilePaths.requireSameFile(file, current)
                    check(!current.directory && current.readable) { "TV file is not readable" }
                    var transferred = 0L
                    progress.update(0, current.size)
                    checkNotNull(context.contentResolver.openOutputStream(destination, "wt")) { "Cannot open phone destination" }.use { stream ->
                        val counted = object : ForwardingSink(stream.sink()) {
                            override fun write(source: Buffer, byteCount: Long) {
                                operationContext.ensureActive()
                                check(session.matches(binding)) { "Selected TV changed" }
                                check(byteCount <= current.size - transferred) { "TV file grew during download" }
                                super.write(source, byteCount)
                                transferred += byteCount
                                progress.update(transferred, current.size)
                            }
                        }
                        counted.use { check(connection.pull(it, current.path) is SyncResult.Success) { "TV download failed" } }
                    }
                    operationContext.ensureActive()
                    check(transferred == current.size) { "TV file changed or download was incomplete" }
                    val after = parseEntry(request(connection, helper, "stat", current.path))
                    TvFilePaths.requireSameFile(current, after)
                    progress.update(transferred, transferred)
                }
            }
        } catch (failure: Throwable) {
            discardCreatedDownload(destination)
            throw failure
        }
    }

    /** Only call for the exact new URI returned by this screen's CreateDocument request. */
    suspend fun discardCreatedDownload(destination: Uri): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        if (destination.scheme != "content") return@withContext false
        runCatching { context.contentResolver.delete(destination, null, null) > 0 }.getOrDefault(false)
    }

    private suspend fun <T> mutate(binding: TvBinding, label: String, action: suspend (Dadb, String) -> T): T =
        tasks.run(binding, "$label · ${binding.device.displayName}") { withTransport(binding, action) }

    private suspend fun <T> withTransport(binding: TvBinding, action: suspend (Dadb, String) -> T): T = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        check(session.matches(binding)) { "Selected TV changed" }
        session.openBound(binding, 15_000).use { connection ->
            val helper = helpers.ensureFiles(connection)
            currentCoroutineContext().ensureActive()
            check(session.matches(binding)) { "Selected TV changed" }
            action(connection, helper).also {
                currentCoroutineContext().ensureActive()
                check(session.matches(binding)) { "Selected TV changed" }
            }
        }
    }

    private fun request(connection: Dadb, helper: String, vararg arguments: String): JSONObject {
        val command = listOf("env", "CLASSPATH=$helper", "app_process", "/", "TelaFileHelper") + arguments
        val raw = connection.open(rawExecService(command)).use { it.source.inputStream().readBounded(2 * 1024 * 1024).toString(Charsets.UTF_8) }
        val trimmed = raw.trim()
        check(trimmed.startsWith('{') && trimmed.endsWith('}')) { "Invalid TV helper response; no directory data was accepted" }
        val parser = JSONTokener(trimmed)
        val response = parser.nextValue() as? JSONObject ?: throw IOException("TV helper did not return an object")
        check(parser.nextClean() == '\u0000') { "Unexpected data after TV helper response" }
        check(response.getBoolean("ok")) { response.optString("error", "TV file operation failed").take(1024) }
        return response.getJSONObject("data")
    }

    companion object {
        internal fun parseEntry(item: JSONObject): TvFileEntry {
            val name = TvFilePaths.name(item.getString("name"))
            val path = TvFilePaths.path(item.getString("path"))
            require(path.substringAfterLast('/') == name) { "TV filename does not match its path" }
            return TvFileEntry(
                name = name, path = path,
                directory = item.getBoolean("directory"), size = item.getLong("size").also { require(it >= 0) },
                modified = item.getLong("modified").also { require(it >= 0) },
                readable = item.getBoolean("readable"), writable = item.getBoolean("writable"),
            )
        }
        internal fun parseDirectory(data: JSONObject): TvDirectory {
            val path = TvFilePaths.path(data.getString("path"))
            val entries = data.getJSONArray("entries")
            require(entries.length() <= 3000)
            val files = (0 until entries.length()).map { index ->
                parseEntry(entries.getJSONObject(index)).also {
                    require(it.path.substringBeforeLast('/') == path) { "Entry outside requested directory" }
                }
            }
            require(files.map { it.path }.distinct().size == files.size) { "Duplicate TV directory entries" }
            return TvDirectory(path, files, data.getBoolean("writable"))
        }
    }
}
