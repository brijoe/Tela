package app.tela.feature.files

import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.Canvas
import androidx.compose.material3.Icon
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import app.tela.ui.TelaIcons
import app.tela.ui.PageHeader
import app.tela.ui.HeaderAction
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tela.ui.telaViewModel
import app.tela.AppContainer
import app.tela.R
import app.tela.core.adb.TvBinding
import app.tela.core.data.DeviceTaskStatus
import app.tela.core.data.FileConflict
import app.tela.core.data.FileBrowserMemory
import app.tela.core.data.FileBrowserSnapshot
import app.tela.core.data.TvDirectory
import app.tela.core.data.TvFileConflict
import app.tela.core.data.TvFileEntry
import app.tela.core.data.TvFilePaths
import app.tela.ui.TelaCard
import app.tela.ui.theme.Danger
import app.tela.ui.theme.TextMuted
import app.tela.ui.theme.TextPrimary
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class FilesTaskOwner(
    private val deviceId: String?,
    private val memory: FileBrowserMemory,
) : androidx.lifecycle.ViewModel() {
    private val restored = deviceId?.let(memory::restore)
    val scope: kotlinx.coroutines.CoroutineScope get() = viewModelScope
    val browser = FileBrowserSession(restoredFromMemory = restored != null)
    val roots = mutableStateOf(restored?.roots.orEmpty())
    val directory = mutableStateOf(restored?.directory)
    val downloadsPath = mutableStateOf(restored?.downloadsPath)
    val attemptedPath = mutableStateOf(restored?.attemptedPath)
    val error = mutableStateOf<String?>(null)
    val listState = androidx.compose.foundation.lazy.LazyListState(
        firstVisibleItemIndex = restored?.scrollIndex ?: 0,
        firstVisibleItemScrollOffset = restored?.scrollOffset ?: 0,
    )
    var needsRefresh = false

    fun markBrowserChanged() {
        needsRefresh = true
        deviceId?.let(memory::forget)
    }

    fun rememberBrowser() {
        if (needsRefresh) return
        val id = deviceId ?: return
        val shown = directory.value ?: return
        val availableRoots = roots.value
        if (availableRoots.isEmpty()) return
        memory.save(id, FileBrowserSnapshot(
            roots = availableRoots,
            directory = shown,
            downloadsPath = downloadsPath.value,
            attemptedPath = shown.path,
            scrollIndex = listState.firstVisibleItemIndex,
            scrollOffset = listState.firstVisibleItemScrollOffset,
        ))
    }

    override fun onCleared() { rememberBrowser() }
}

@Composable
private fun FileEntryIcon(directory: Boolean) {
    val tint = TextMuted
    Canvas(Modifier.size(26.dp)) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        val line = Stroke(width = 1.7f * sx, cap = StrokeCap.Round)
        val outline = Path().apply {
            if (directory) {
                moveTo(3f * sx, 6f * sy); lineTo(9f * sx, 6f * sy)
                lineTo(11f * sx, 8f * sy); lineTo(21f * sx, 8f * sy)
                lineTo(21f * sx, 19f * sy); lineTo(3f * sx, 19f * sy); close()
            } else {
                moveTo(6f * sx, 3f * sy); lineTo(14f * sx, 3f * sy)
                lineTo(19f * sx, 8f * sy); lineTo(19f * sx, 21f * sy)
                lineTo(6f * sx, 21f * sy); close()
                moveTo(14f * sx, 3f * sy); lineTo(14f * sx, 8f * sy); lineTo(19f * sx, 8f * sy)
            }
        }
        drawPath(outline, tint, style = line)
        if (!directory) {
            drawLine(tint, Offset(9f * sx, 12f * sy), Offset(16f * sx, 12f * sy), strokeWidth = line.width, cap = StrokeCap.Round)
            drawLine(tint, Offset(9f * sx, 16f * sy), Offset(16f * sx, 16f * sy), strokeWidth = line.width, cap = StrokeCap.Round)
        }
    }
}

private data class UploadSelection(val binding: TvBinding, val directory: String, val uri: Uri, val name: String)
private data class DownloadSelection(val binding: TvBinding, val file: TvFileEntry)
private data class NameOperation(val file: TvFileEntry?)

@Composable
internal fun FilesScreen(container: AppContainer, onBack: () -> Unit) {
    val connection by container.session.state.collectAsStateWithLifecycle()
    val binding = remember(connection) { runCatching { container.files.binding() }.getOrNull() }
    val resources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val owner = telaViewModel { FilesTaskOwner(binding?.device?.id, container.fileBrowserMemory) }
    val operationScope = owner.scope
    var roots by owner.roots
    var directory by owner.directory
    var downloadsPath by owner.downloadsPath
    var error by owner.error
    var loading by remember(binding?.key) { mutableStateOf(false) }
    var selected by remember(binding?.key) { mutableStateOf<TvFileEntry?>(null) }
    var deleting by remember(binding?.key) { mutableStateOf<TvFileEntry?>(null) }
    var naming by remember(binding?.key) { mutableStateOf<NameOperation?>(null) }
    var pendingUpload by remember { mutableStateOf<Pair<TvBinding, String>?>(null) }
    var conflict by remember { mutableStateOf<UploadSelection?>(null) }
    var replacing by remember { mutableStateOf<UploadSelection?>(null) }
    var pendingDownload by remember { mutableStateOf<DownloadSelection?>(null) }
    val tasks by container.tasks.tasks.collectAsStateWithLifecycle()
    var navigationVersion by remember(binding?.key) { mutableStateOf(0) }
    var attemptedPath by owner.attemptedPath
    val currentBinding = rememberUpdatedState(binding)
    val currentDirectory = rememberUpdatedState(directory)
    val screenActive = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    DisposableEffect(Unit) {
        screenActive.set(true)
        onDispose {
            owner.rememberBrowser()
            screenActive.set(false)
            owner.browser.interruptedBeforeResult(owner.directory.value != null || owner.error.value != null)
        }
    }
    fun current(target: TvBinding): Boolean = screenActive.get() &&
        currentBinding.value?.key == target.key && container.files.matches(target)
    fun showFailure(target: TvBinding, failure: Throwable) {
        if (current(target)) error = failure.message ?: failure.javaClass.simpleName
    }
    fun load(path: String) {
        val target = binding ?: return
        if (!current(target)) return
        val request = ++navigationVersion
        val navigating = attemptedPath != path
        owner.needsRefresh = false
        attemptedPath = path
        directory = null
        selected = null
        deleting = null
        naming = null
        loading = true
        error = null
        scope.launch {
            try {
                val result = container.files.list(target, path)
                if (current(target) && request == navigationVersion) {
                    directory = result
                    if (navigating) owner.listState.scrollToItem(0)
                    owner.rememberBrowser()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (current(target) && request == navigationVersion) { directory = null; showFailure(target, failure) }
            } finally { if (current(target) && request == navigationVersion) loading = false }
        }
    }
    fun upload(selection: UploadSelection, policy: FileConflict) {
        if (!current(selection.binding)) return
        operationScope.launch {
            try {
                container.files.upload(selection.binding, selection.directory, selection.name, selection.uri, policy)
                if (owner.attemptedPath.value == selection.directory && container.files.matches(selection.binding)) {
                    if (current(selection.binding)) load(selection.directory) else owner.markBrowserChanged()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: TvFileConflict) { if (current(selection.binding)) conflict = selection }
            catch (failure: Exception) { showFailure(selection.binding, failure) }
        }
    }
    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val pending = pendingUpload
        pendingUpload = null
        if (uri != null && pending != null) scope.launch {
            try {
                check(current(pending.first)) { resources.getString(R.string.files_changed) }
                val filename = withContext(Dispatchers.IO) {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
                } ?: throw IllegalStateException("Document provider did not supply a filename")
                if (current(pending.first)) {
                    val selection = UploadSelection(pending.first, pending.second, uri, TvFilePaths.name(filename))
                    upload(selection, FileConflict.FAIL)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { showFailure(pending.first, failure) }
        }
    }
    val downloadPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pending = pendingDownload
        pendingDownload = null
        if (uri != null && pending != null) operationScope.launch {
            if (!current(pending.binding)) {
                container.files.discardCreatedDownload(uri)
            } else {
                try {
                    container.files.download(pending.binding, pending.file, uri)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { showFailure(pending.binding, failure) }
            }
        }
    }

    LaunchedEffect(binding?.key) {
        conflict = null
        replacing = null
        if (binding != null) {
            if (owner.needsRefresh && attemptedPath != null) {
                load(checkNotNull(attemptedPath))
                return@LaunchedEffect
            }
            if (!owner.browser.beginInitialRead()) return@LaunchedEffect
            val target = binding
            loading = true
            directory = null
            error = null
            try {
                val availableRoots = container.files.roots(target)
                val shared = availableRoots.firstOrNull { it.path == "/storage/emulated/0" || it.path == TvFilePaths.shared }
                var downloads: String? = null
                val preferred = shared?.let { root ->
                    val result = container.files.list(target, root.path)
                    downloads = result.entries.firstOrNull { it.name == "Download" && it.directory && it.readable }?.path
                    downloads ?: root.path
                } ?: availableRoots.firstOrNull()?.path
                check(preferred != null) { resources.getString(R.string.files_no_roots) }
                val result = container.files.list(target, preferred)
                if (current(target)) {
                    roots = availableRoots
                    downloadsPath = downloads
                    attemptedPath = preferred
                    directory = result
                    owner.rememberBrowser()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { if (current(target)) { directory = null; showFailure(target, failure) } }
            finally { if (current(target)) loading = false }
        }
    }
    val parent = directory?.let { TvFilePaths.parent(it.path, roots.map { root -> root.path }) }
    BackHandler {
        when {
            selected != null -> selected = null
            parent != null -> load(parent)
            else -> onBack()
        }
    }
    var more by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var showTransfers by remember { mutableStateOf(false) }
    val activeTasks = tasks.filter { it.binding.key == binding?.key && it.status == DeviceTaskStatus.RUNNING }
    val visibleTasks = tasks.filter { it.binding.device.id == binding?.device?.id }.takeLast(20).reversed()
    val entries = if (error == null) directory?.entries.orEmpty() else emptyList()
    val sharedLabel = stringResource(R.string.files_shared)
    val currentPath = directory?.path ?: attemptedPath
    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title = stringResource(R.string.files_title),
            deviceName = binding?.device?.displayName,
            onBack = onBack,
        ) {
            HeaderAction(
                icon = TelaIcons.Plus,
                description = stringResource(R.string.files_upload),
                emphasized = true,
                enabled = !loading && error == null && directory?.writable == true && binding != null,
                onClick = {
                    val target = binding
                    val path = directory?.path
                    if (target != null && path != null) {
                        pendingUpload = target to path
                        uploadPicker.launch(arrayOf("*/*"))
                    }
                },
            )
            androidx.compose.foundation.layout.Box {
                HeaderAction(
                    icon = TelaIcons.More,
                    description = stringResource(R.string.files_actions),
                    onClick = { more = true },
                )
                androidx.compose.material3.DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(stringResource(R.string.files_refresh)) },
                        enabled = binding != null && !loading,
                        onClick = { more = false; load(currentPath ?: TvFilePaths.downloads) },
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(stringResource(R.string.files_new_folder)) },
                        enabled = directory?.writable == true && error == null && !loading,
                        onClick = { more = false; naming = NameOperation(null) },
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(stringResource(R.string.files_tasks)) },
                        onClick = { more = false; showTransfers = true },
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(stringResource(R.string.files_help)) },
                        onClick = { more = false; showHelp = true },
                    )
                }
            }
        }
        if (binding == null) {
            androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.files_unavailable), color = TextMuted, fontSize = 12.sp)
            }
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                roots.forEach { root ->
                    val isShared = root.path == "/storage/emulated/0" || root.path == TvFilePaths.shared
                    val isSelected = currentPath?.let { it == root.path || it.startsWith(root.path + "/") } == true && currentPath != downloadsPath
                    androidx.compose.material3.FilterChip(
                        selected = isSelected,
                        onClick = { load(root.path) },
                        label = { Text(if (isShared) sharedLabel else stringResource(R.string.files_usb, root.name), fontSize = 11.sp) },
                    )
                }
                downloadsPath?.let { download ->
                    androidx.compose.material3.FilterChip(
                        selected = currentPath == download || currentPath?.startsWith("$download/") == true,
                        onClick = { load(download) }, label = { Text(stringResource(R.string.files_downloads), fontSize = 11.sp) },
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 7.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.IconButton(enabled = parent != null && !loading, onClick = { parent?.let(::load) }) {
                    Icon(TelaIcons.ChevronUp, stringResource(R.string.files_up), modifier = Modifier.size(18.dp), tint = if (parent != null) TextMuted else TextMuted.copy(alpha = .35f))
                }
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    fileBreadcrumbs(currentPath.orEmpty(), roots.map { it.path }, sharedLabel).forEachIndexed { index, crumb ->
                        if (index > 0) Icon(TelaIcons.ChevronRight, null, modifier = Modifier.size(12.dp), tint = TextMuted.copy(alpha = .6f))
                        Text(
                            if (crumb.path == downloadsPath) stringResource(R.string.files_downloads) else crumb.label,
                            fontSize = 11.sp, color = if (crumb.path == currentPath) TextPrimary else TextMuted, maxLines = 1,
                            modifier = Modifier.clickable(enabled = !loading) { load(crumb.path) }.padding(horizontal = 6.dp, vertical = 13.dp),
                        )
                    }
                }
                if (!loading && error == null && directory != null) Text(stringResource(R.string.files_item_count, entries.size), fontSize = 10.sp, color = TextMuted)
            }
            HorizontalDivider(color = app.tela.ui.theme.Line)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            activeTasks.takeLast(1).forEach { task ->
                Row(Modifier.fillMaxWidth().background(app.tela.ui.theme.Surface).padding(start = 18.dp, end = 8.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { showTransfers = true }) {
                        Text(task.label, fontSize = 11.sp, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (task.total != null && task.total > 0) {
                            LinearProgressIndicator(progress = { (task.bytes.toFloat() / task.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                            Text(stringResource(R.string.files_bytes, Formatter.formatFileSize(context, task.bytes), Formatter.formatFileSize(context, task.total)), color = TextMuted, fontSize = 10.sp)
                        } else Text(Formatter.formatFileSize(context, task.bytes), color = TextMuted, fontSize = 10.sp)
                    }
                    TextButton(onClick = { container.tasks.cancel(task.id) }) { Text(stringResource(R.string.files_cancel), fontSize = 11.sp) }
                }
            }
            androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    error != null -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(TelaIcons.Info, null, tint = Danger, modifier = Modifier.size(28.dp))
                        Text(stringResource(R.string.files_error, error.orEmpty()), color = Danger, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                        TextButton(onClick = { load(attemptedPath ?: TvFilePaths.downloads) }) { Text(stringResource(R.string.files_retry)) }
                    }
                    loading && directory == null -> Text(stringResource(R.string.files_loading), color = TextMuted, fontSize = 12.sp, modifier = Modifier.align(Alignment.Center))
                    directory != null && entries.isEmpty() -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        FileEntryIcon(true)
                        Text(stringResource(R.string.files_empty), color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
                    }
                    else -> LazyColumn(Modifier.fillMaxSize(), state = owner.listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 4.dp)) {
                        items(entries, key = { it.path }) { file ->
                            Row(
                                Modifier.fillMaxWidth().height(76.dp).clickable(enabled = file.readable) { if (file.directory) load(file.path) else selected = file },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                androidx.compose.foundation.layout.Box(Modifier.size(42.dp).background(if (file.directory) Color(0x192DA9D5) else Color(0x196C8CFF), androidx.compose.foundation.shape.RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                                    FileEntryIcon(file.directory)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(file.name, color = TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val size = if (file.directory) resources.getString(R.string.files_folder) else Formatter.formatFileSize(context, file.size)
                                    val date = if (file.modified > 0) DateFormat.getDateInstance(DateFormat.SHORT).format(Date(file.modified)) else null
                                    Text(if (date == null) size else "$size · $date", color = TextMuted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp), maxLines = 1)
                                    if (!file.readable) Text(stringResource(R.string.files_no_access), color = Danger, fontSize = 10.sp)
                                }
                                androidx.compose.material3.IconButton(onClick = { selected = file }, modifier = Modifier.size(40.dp)) {
                                    Icon(TelaIcons.More, stringResource(R.string.files_actions), modifier = Modifier.size(19.dp), tint = TextMuted)
                                }
                            }
                            HorizontalDivider(color = app.tela.ui.theme.Line)
                        }
                    }
                }
            }
        }
    }
    if (showHelp) AlertDialog(
        onDismissRequest = { showHelp = false },
        title = { Text(stringResource(R.string.files_help)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.files_notice), fontSize = 12.sp)
            Text(stringResource(R.string.files_partial_download), fontSize = 12.sp)
        } },
        confirmButton = { TextButton(onClick = { showHelp = false }) { Text(stringResource(R.string.action_close)) } },
    )
    if (showTransfers) AlertDialog(
        onDismissRequest = { showTransfers = false },
        title = { Text(stringResource(R.string.files_tasks)) },
        text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (visibleTasks.isEmpty()) Text(stringResource(R.string.files_no_tasks), color = TextMuted, fontSize = 12.sp)
            visibleTasks.forEach { task ->
                Column {
                    Text(task.label, fontSize = 12.sp, maxLines = 2)
                    Text(stringResource(when (task.status) {
                        DeviceTaskStatus.RUNNING -> R.string.files_running
                        DeviceTaskStatus.SUCCEEDED -> R.string.files_succeeded
                        DeviceTaskStatus.FAILED -> R.string.files_failed
                        DeviceTaskStatus.CANCELLED -> R.string.files_cancelled
                    }), color = TextMuted, fontSize = 10.sp)
                    if (task.bytes > 0) Text(Formatter.formatFileSize(context, task.bytes), fontSize = 10.sp, color = TextMuted)
                    task.error?.let { Text(it, color = Danger, fontSize = 10.sp, maxLines = 3) }
                    if (task.status == DeviceTaskStatus.RUNNING) TextButton(onClick = { container.tasks.cancel(task.id) }) { Text(stringResource(R.string.files_cancel)) }
                }
            }
        } },
        confirmButton = { TextButton(onClick = { showTransfers = false }) { Text(stringResource(R.string.action_close)) } },
    )

    selected?.let { file ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(file.name) }, text = {
            Column {
                if (!file.directory && file.readable) TextButton(onClick = {
                    pendingDownload = DownloadSelection(binding ?: return@TextButton, file)
                    selected = null
                    downloadPicker.launch(file.name)
                }) { Text(stringResource(R.string.files_download)) }
                if (directory?.writable == true && !file.directory) TextButton(onClick = { selected = null; naming = NameOperation(file) }) { Text(stringResource(R.string.files_rename)) }
                if (directory?.writable == true) TextButton(onClick = { selected = null; deleting = file }) { Text(stringResource(R.string.files_delete), color = Danger) }
            }
        }, confirmButton = { TextButton(onClick = { selected = null }) { Text(stringResource(R.string.files_cancel)) } })
    }
    naming?.let { operation ->
        var name by remember(operation) { mutableStateOf(operation.file?.name.orEmpty()) }
        val valid = runCatching { TvFilePaths.name(name) }.isSuccess
        AlertDialog(onDismissRequest = { naming = null }, title = { Text(stringResource(if (operation.file == null) R.string.files_new_folder else R.string.files_rename)) },
            text = { Column {
                Text(stringResource(if (operation.file == null) R.string.files_mkdir_body else R.string.files_rename_body, binding?.device?.displayName.orEmpty()), fontSize = 12.sp)
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text(stringResource(R.string.files_name)) }, isError = name.isNotEmpty() && !valid)
            } }, confirmButton = { TextButton(enabled = valid, onClick = {
                val target = binding ?: return@TextButton
                val path = directory?.path ?: return@TextButton
                naming = null
                scope.launch {
                    try {
                        if (operation.file == null) container.files.mkdir(target, path, name) else container.files.rename(target, operation.file, name)
                        if (current(target)) load(path)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { showFailure(target, failure) }
                }
            }) { Text(stringResource(R.string.files_confirm)) } }, dismissButton = { TextButton(onClick = { naming = null }) { Text(stringResource(R.string.files_cancel)) } })
    }
    deleting?.let { file ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.files_delete_title, file.name, binding?.device?.displayName.orEmpty())) },
            text = { Text(stringResource(R.string.files_delete_body)) }, confirmButton = { TextButton(onClick = {
                val target = binding ?: return@TextButton
                deleting = null
                scope.launch {
                    try {
                        container.files.remove(target, file)
                        if (current(target)) currentDirectory.value?.path?.let(::load)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { showFailure(target, failure) }
                }
            }) { Text(stringResource(R.string.files_delete), color = Danger) } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.files_cancel)) } })
    }
    conflict?.takeIf { current(it.binding) }?.let { selection ->
        AlertDialog(onDismissRequest = { conflict = null }, title = { Text(stringResource(R.string.files_conflict_title, selection.name)) },
            text = { Text(stringResource(R.string.files_conflict_body, selection.binding.device.displayName)) },
            confirmButton = { TextButton(onClick = { conflict = null; upload(selection, FileConflict.KEEP_BOTH) }) { Text(stringResource(R.string.files_keep_both)) } },
            dismissButton = { Row {
                TextButton(onClick = { conflict = null; replacing = selection }) { Text(stringResource(R.string.files_replace), color = Danger) }
                TextButton(onClick = { conflict = null }) { Text(stringResource(R.string.files_cancel)) }
            } })
    }
    replacing?.takeIf { current(it.binding) }?.let { selection ->
        AlertDialog(onDismissRequest = { replacing = null }, title = { Text(stringResource(R.string.files_replace_title, selection.name, selection.binding.device.displayName)) },
            text = { Text(stringResource(R.string.files_replace_body)) }, confirmButton = { TextButton(onClick = { replacing = null; upload(selection, FileConflict.REPLACE) }) { Text(stringResource(R.string.files_replace), color = Danger) } },
            dismissButton = { TextButton(onClick = { replacing = null }) { Text(stringResource(R.string.files_cancel)) } })
    }
}
