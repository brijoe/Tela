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
import app.tela.feature.share.SharedUploadRequest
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
    private var cleared = false
    val scope: kotlinx.coroutines.CoroutineScope get() = viewModelScope
    val browser = FileBrowserSession(restoredFromMemory = restored != null)
    val roots = mutableStateOf(restored?.roots.orEmpty())
    val directory = mutableStateOf(restored?.directory)
    val downloadsPath = mutableStateOf(restored?.downloadsPath)
    val attemptedPath = mutableStateOf(restored?.attemptedPath)
    val error = mutableStateOf<String?>(null)
    val listState = mutableStateOf(androidx.compose.foundation.lazy.LazyListState(
        firstVisibleItemIndex = restored?.scrollIndex ?: 0,
        firstVisibleItemScrollOffset = restored?.scrollOffset ?: 0,
    ))
    var needsRefresh = false

    fun cachedDirectory(path: String): FileBrowserSnapshot? = deviceId?.let { memory.restoreDirectory(it, path) }

    fun invalidateDirectory(path: String, descendants: Boolean = false) {
        if (sameDirectory(attemptedPath.value, path) || descendants && filePathInTree(attemptedPath.value, path)) needsRefresh = true
        deviceId?.let { memory.invalidateDirectory(it, path, descendants) }
    }

    fun markBrowserChanged(path: String? = null) {
        browser.contentChanged()
        val parent = path?.let { TvFilePaths.parent(TvFilePaths.canonicalAlias(it), roots.value.map { root -> TvFilePaths.canonicalAlias(root.path) }) }
        if (path == null || sameDirectory(attemptedPath.value, path) || sameDirectory(attemptedPath.value, parent)) needsRefresh = true
        deviceId?.let { id ->
            if (path == null) memory.forget(id) else {
                memory.invalidateDirectory(id, path)
                parent?.let { memory.invalidateDirectory(id, it) }
            }
        }
    }

    fun cacheDirectory(shown: TvDirectory, scrollIndex: Int = 0, scrollOffset: Int = 0) {
        if (cleared) return
        val id = deviceId ?: return
        val availableRoots = roots.value
        if (availableRoots.isEmpty()) return
        val safeIndex = scrollIndex.coerceIn(0, shown.entries.lastIndex.coerceAtLeast(0))
        memory.save(id, FileBrowserSnapshot(
            roots = availableRoots,
            directory = shown,
            downloadsPath = downloadsPath.value,
            attemptedPath = shown.path,
            scrollIndex = safeIndex,
            scrollOffset = if (shown.entries.isEmpty() || safeIndex != scrollIndex) 0 else scrollOffset,
        ))
    }

    fun rememberBrowser() {
        if (cleared || needsRefresh) return
        val shown = directory.value ?: return
        cacheDirectory(shown, listState.value.firstVisibleItemIndex, listState.value.firstVisibleItemScrollOffset)
    }

    fun showCached(snapshot: FileBrowserSnapshot) {
        roots.value = snapshot.roots
        downloadsPath.value = snapshot.downloadsPath
        attemptedPath.value = snapshot.directory.path
        directory.value = snapshot.directory
        listState.value = androidx.compose.foundation.lazy.LazyListState(snapshot.scrollIndex, snapshot.scrollOffset)
        needsRefresh = false
        rememberBrowser()
    }

    override fun onCleared() {
        rememberBrowser()
        cleared = true
    }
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

private data class UploadSelection(
    val binding: TvBinding, val directory: String, val uri: Uri, val name: String,
    val shareId: String? = null,
    val shareAttempt: Long? = null,
)
private data class DownloadSelection(val binding: TvBinding, val file: TvFileEntry)
private data class NameOperation(val file: TvFileEntry?)
private data class FileActionSelection(val binding: TvBinding, val file: TvFileEntry, val directory: String)

private fun sameDirectory(left: String?, right: String?): Boolean =
    left != null && right != null && TvFilePaths.canonicalAlias(left) == TvFilePaths.canonicalAlias(right)

@Composable
private fun FileMenuAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, destructive: Boolean = false, onClick: () -> Unit) {
    val tint = if (destructive) Danger else TextPrimary
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(21.dp))
        Text(label, color = tint, fontSize = 14.sp)
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun FilesScreen(
    container: AppContainer,
    onBack: () -> Unit,
    sharedUpload: SharedUploadRequest? = null,
    onSharedUploadStart: (String) -> Long? = { null },
    onSharedUploadFinish: (String, Long, Boolean) -> Unit = { _, _, _ -> },
    onSharedChooseTarget: () -> Unit = {},
) {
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
    var selected by remember(binding?.key) { mutableStateOf<FileActionSelection?>(null) }
    var deleting by remember(binding?.key) { mutableStateOf<FileActionSelection?>(null) }
    var naming by remember(binding?.key) { mutableStateOf<NameOperation?>(null) }
    var pendingUpload by remember { mutableStateOf<Pair<TvBinding, String>?>(null) }
    var conflict by remember { mutableStateOf<UploadSelection?>(null) }
    var replacing by remember { mutableStateOf<UploadSelection?>(null) }
    var sharedConfirmation by remember(binding?.key, sharedUpload?.id) { mutableStateOf<Pair<SharedUploadRequest, UploadSelection>?>(null) }
    val currentSharedUpload = rememberUpdatedState(sharedUpload)
    var pendingDownload by remember { mutableStateOf<DownloadSelection?>(null) }
    val tasks by container.tasks.tasks.collectAsStateWithLifecycle()
    var navigationVersion by remember(binding?.key) { mutableStateOf(0) }
    var attemptedPath by owner.attemptedPath
    val currentBinding = rememberUpdatedState(binding)
    val currentDirectory = rememberUpdatedState(directory)
    val screenActive = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    var directoryRead by remember(binding?.key) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun finishSharedUpload(selection: UploadSelection, succeeded: Boolean) {
        val id = selection.shareId ?: return
        val token = selection.shareAttempt ?: return
        onSharedUploadFinish(id, token, succeeded)
    }
    DisposableEffect(Unit) {
        screenActive.set(true)
        onDispose {
            owner.rememberBrowser()
            screenActive.set(false)
            owner.browser.interruptedBeforeResult(owner.directory.value != null || owner.error.value != null)
            listOfNotNull(conflict, replacing).distinctBy { it.shareId to it.shareAttempt }.forEach { finishSharedUpload(it, false) }
        }
    }
    fun current(target: TvBinding): Boolean = screenActive.get() &&
        currentBinding.value?.key == target.key && container.files.matches(target)
    fun showFailure(target: TvBinding, failure: Throwable) {
        if (current(target)) scope.launch {
            snackbar.showSnackbar(resources.getString(R.string.files_error, failure.message ?: failure.javaClass.simpleName))
        }
    }
    fun load(path: String, force: Boolean = false) {
        val target = binding ?: return
        if (!current(target)) return
        directoryRead?.cancel()
        val request = ++navigationVersion
        val contentVersion = owner.browser.captureReadVersion()
        owner.rememberBrowser()
        val navigating = !sameDirectory(directory?.path, path)
        attemptedPath = path
        selected = null
        deleting = null
        naming = null
        error = null
        if (!force) owner.cachedDirectory(path)?.let { cached ->
            owner.showCached(cached)
            loading = false
            return
        }
        if (navigating) {
            directory = null
            owner.listState.value = androidx.compose.foundation.lazy.LazyListState()
        }
        loading = true
        directoryRead = scope.launch {
            try {
                if (roots.isEmpty()) {
                    val available = container.files.roots(target)
                    if (!current(target) || request != navigationVersion) return@launch
                    roots = available
                }
                val result = container.files.list(target, path)
                if (current(target) && request == navigationVersion) {
                    if (!owner.browser.acceptsReadResult(contentVersion)) {
                        if (owner.needsRefresh || directory == null) load(path, force = true)
                        return@launch
                    }
                    directory = result
                    attemptedPath = result.path
                    owner.needsRefresh = false
                    owner.rememberBrowser()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (current(target) && request == navigationVersion) {
                    if (!owner.browser.acceptsReadResult(contentVersion)) {
                        if (owner.needsRefresh || directory == null) load(path, force = true)
                    } else if (directory == null) error = failure.message ?: failure.javaClass.simpleName
                    else showFailure(target, failure)
                }
            } finally { if (current(target) && request == navigationVersion) loading = false }
        }
    }
    fun upload(selection: UploadSelection, policy: FileConflict) {
        if (!current(selection.binding)) {
            finishSharedUpload(selection, false)
            return
        }
        operationScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            var succeeded = false
            var awaitingConflict = false
            owner.markBrowserChanged(selection.directory)
            try {
                container.files.upload(selection.binding, selection.directory, selection.name, selection.uri, policy)
                succeeded = true
                owner.markBrowserChanged(selection.directory)
                if (sameDirectory(owner.attemptedPath.value, selection.directory) && container.files.matches(selection.binding)) {
                    if (current(selection.binding)) load(selection.directory, force = true) else owner.markBrowserChanged(selection.directory)
                }
            } catch (cancelled: CancellationException) {
                owner.markBrowserChanged(selection.directory)
                throw cancelled
            } catch (_: TvFileConflict) {
                if (current(selection.binding)) {
                    awaitingConflict = true
                    conflict = selection
                }
            } catch (failure: Exception) {
                owner.markBrowserChanged(selection.directory)
                showFailure(selection.binding, failure)
            } finally {
                if (!awaitingConflict) finishSharedUpload(selection, succeeded)
            }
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
        listOfNotNull(conflict, replacing).distinctBy { it.shareId to it.shareAttempt }.forEach { finishSharedUpload(it, false) }
        conflict = null
        replacing = null
        val target = binding ?: return@LaunchedEffect
        if (owner.needsRefresh && attemptedPath != null) {
            load(checkNotNull(attemptedPath), force = true)
            return@LaunchedEffect
        }
        if (directory == null && attemptedPath != null && error == null) {
            load(checkNotNull(attemptedPath))
            return@LaunchedEffect
        }
        if (!owner.browser.beginInitialRead()) return@LaunchedEffect
        val request = ++navigationVersion
        val contentVersion = owner.browser.captureReadVersion()
        directoryRead = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
        loading = true
        error = null
        try {
            val availableRoots = container.files.roots(target)
            val shared = availableRoots.firstOrNull { it.path == "/storage/emulated/0" || it.path == TvFilePaths.shared }
            val sharedDirectory = shared?.let { container.files.list(target, it.path) }
            val downloads = sharedDirectory?.entries?.firstOrNull { it.name == "Download" && it.directory && it.readable }?.path
            val preferred = downloads ?: shared?.path ?: availableRoots.firstOrNull()?.path
            check(preferred != null) { resources.getString(R.string.files_no_roots) }
            val result = sharedDirectory?.takeIf { sameDirectory(it.path, preferred) } ?: container.files.list(target, preferred)
            if (current(target) && request == navigationVersion) {
                roots = availableRoots
                downloadsPath = downloads
                if (!owner.browser.acceptsReadResult(contentVersion)) {
                    load(preferred, force = true)
                    return@LaunchedEffect
                }
                sharedDirectory?.takeUnless { sameDirectory(it.path, result.path) }?.let { owner.cacheDirectory(it) }
                attemptedPath = result.path
                directory = result
                owner.needsRefresh = false
                owner.rememberBrowser()
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            if (current(target) && request == navigationVersion) error = failure.message ?: failure.javaClass.simpleName
        } finally { if (current(target) && request == navigationVersion) loading = false }
    }
    val currentPath = directory?.path ?: attemptedPath
    val parent = currentPath?.let { TvFilePaths.parent(TvFilePaths.canonicalAlias(it), roots.map { root -> TvFilePaths.canonicalAlias(root.path) }) }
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
    val entries = directory?.entries.orEmpty()
    val sharedLabel = stringResource(R.string.files_shared)
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title = stringResource(R.string.files_title),
            deviceName = binding?.device?.displayName,
            onBack = { if (parent != null) load(parent) else onBack() },
        ) {
            HeaderAction(
                icon = TelaIcons.Plus,
                description = stringResource(R.string.files_upload),
                emphasized = true,
                enabled = sharedUpload == null && !loading && error == null && directory?.writable == true && binding != null,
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
                        onClick = { more = false; load(currentPath ?: TvFilePaths.downloads, force = true) },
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
        sharedUpload?.let { shared ->
            TelaCard(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), padding = 10) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(shared.name, color = TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(when {
                            shared.targetKey != binding?.key -> R.string.share_upload_target_changed
                            shared.inProgress -> R.string.share_upload_in_progress
                            activeTasks.isNotEmpty() -> R.string.share_wait_for_tasks
                            else -> R.string.share_select_folder_hint
                        }), color = TextMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(
                        enabled = !loading && error == null && directory?.writable == true && binding?.key == shared.targetKey && !shared.inProgress && activeTasks.isEmpty(),
                        onClick = {
                            val target = binding
                            val folder = directory?.path
                            if (target != null && folder != null && current(target) && target.key == shared.targetKey) {
                                sharedConfirmation = shared to UploadSelection(target, folder, Uri.parse(shared.uri), shared.name, shared.id)
                            }
                        },
                    ) { Text(stringResource(R.string.share_upload_here)) }
                }
                if (shared.targetKey != binding?.key) TextButton(onClick = onSharedChooseTarget, enabled = !shared.inProgress) {
                    Text(stringResource(R.string.share_choose_tv))
                }
            }
        }
        if (binding == null) {
            androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.files_unavailable), color = TextMuted, fontSize = 14.sp)
            }
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                roots.forEach { root ->
                    val isShared = root.path == "/storage/emulated/0" || root.path == TvFilePaths.shared
                    val inDownloads = downloadsPath?.let { filePathInTree(currentPath, it) } == true
                    val isSelected = filePathInTree(currentPath, root.path) && !inDownloads
                    androidx.compose.material3.FilterChip(
                        selected = isSelected,
                        onClick = { load(root.path) },
                        label = { Text(if (isShared) sharedLabel else stringResource(R.string.files_usb, root.name), fontSize = 12.sp) },
                    )
                }
                downloadsPath?.let { download ->
                    androidx.compose.material3.FilterChip(
                        selected = filePathInTree(currentPath, download),
                        onClick = { load(download) }, label = { Text(stringResource(R.string.files_downloads), fontSize = 12.sp) },
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 7.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.IconButton(enabled = parent != null, onClick = { parent?.let { load(it) } }) {
                    Icon(TelaIcons.ChevronUp, stringResource(R.string.files_up), modifier = Modifier.size(18.dp), tint = if (parent != null) TextMuted else TextMuted.copy(alpha = .35f))
                }
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    fileBreadcrumbs(currentPath.orEmpty(), roots.map { it.path }, sharedLabel).forEachIndexed { index, crumb ->
                        if (index > 0) Icon(TelaIcons.ChevronRight, null, modifier = Modifier.size(12.dp), tint = TextMuted.copy(alpha = .6f))
                        Text(
                            if (crumb.path == downloadsPath) stringResource(R.string.files_downloads) else crumb.label,
                            fontSize = 12.sp, color = if (crumb.path == currentPath) TextPrimary else TextMuted, maxLines = 1,
                            modifier = Modifier.clickable { load(crumb.path) }.padding(horizontal = 6.dp, vertical = 13.dp),
                        )
                    }
                }
                if (!loading && error == null && directory != null) Text(stringResource(R.string.files_item_count, entries.size), fontSize = 12.sp, color = TextMuted)
            }
            HorizontalDivider(color = app.tela.ui.theme.Line)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            activeTasks.takeLast(1).forEach { task ->
                Row(Modifier.fillMaxWidth().background(app.tela.ui.theme.Surface).padding(start = 18.dp, end = 8.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { showTransfers = true }) {
                        Text(task.label, fontSize = 12.sp, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (task.total != null && task.total > 0) {
                            LinearProgressIndicator(progress = { (task.bytes.toFloat() / task.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                            Text(stringResource(R.string.files_bytes, Formatter.formatFileSize(context, task.bytes), Formatter.formatFileSize(context, task.total)), color = TextMuted, fontSize = 12.sp)
                        } else Text(if (task.bytes > 0) Formatter.formatFileSize(context, task.bytes) else resources.getString(R.string.files_working), color = TextMuted, fontSize = 12.sp)
                    }
                    TextButton(onClick = { container.tasks.cancel(task.id) }) { Text(stringResource(R.string.files_cancel), fontSize = 12.sp) }
                }
            }
            androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    error != null -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(TelaIcons.Info, null, tint = Danger, modifier = Modifier.size(28.dp))
                        Text(stringResource(R.string.files_error, error.orEmpty()), color = Danger, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                        TextButton(onClick = { load(attemptedPath ?: TvFilePaths.downloads, force = true) }) { Text(stringResource(R.string.files_retry)) }
                    }
                    loading && directory == null -> Text(stringResource(R.string.files_loading), color = TextMuted, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))
                    directory != null && entries.isEmpty() -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        FileEntryIcon(true)
                        Text(stringResource(R.string.files_empty), color = TextMuted, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
                    }
                    else -> LazyColumn(Modifier.fillMaxSize(), state = owner.listState.value, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 4.dp)) {
                        items(entries, key = { it.path }) { file ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(vertical = 8.dp).clickable(enabled = file.readable) { if (file.directory) load(file.path) else binding?.let { selected = FileActionSelection(it, file, file.path.substringBeforeLast('/')) } },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                androidx.compose.foundation.layout.Box(Modifier.size(42.dp).background(if (file.directory) Color(0x192DA9D5) else Color(0x196C8CFF), androidx.compose.foundation.shape.RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                                    FileEntryIcon(file.directory)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(file.name, color = TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val size = if (file.directory) resources.getString(R.string.files_folder) else Formatter.formatFileSize(context, file.size)
                                    val date = if (file.modified > 0) DateFormat.getDateInstance(DateFormat.SHORT).format(Date(file.modified)) else null
                                    Text(if (date == null) size else "$size · $date", color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp), maxLines = 1)
                                    if (!file.readable) Text(stringResource(R.string.files_no_access), color = Danger, fontSize = 12.sp)
                                }
                                androidx.compose.material3.IconButton(onClick = { binding?.let { selected = FileActionSelection(it, file, file.path.substringBeforeLast('/')) } }, modifier = Modifier.size(40.dp)) {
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
    androidx.compose.material3.SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 12.dp))
    }
    if (showHelp) AlertDialog(
        onDismissRequest = { showHelp = false },
        title = { Text(stringResource(R.string.files_help)) },
        text = { Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.files_notice), fontSize = 14.sp)
            Text(stringResource(R.string.files_partial_download), fontSize = 14.sp)
        } },
        confirmButton = { TextButton(onClick = { showHelp = false }) { Text(stringResource(R.string.action_close)) } },
    )
    if (showTransfers) AlertDialog(
        onDismissRequest = { showTransfers = false },
        title = { Text(stringResource(R.string.files_tasks)) },
        text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (visibleTasks.isEmpty()) Text(stringResource(R.string.files_no_tasks), color = TextMuted, fontSize = 14.sp)
            visibleTasks.forEach { task ->
                Column {
                    Text(task.label, fontSize = 14.sp, maxLines = 2)
                    Text(stringResource(when (task.status) {
                        DeviceTaskStatus.RUNNING -> R.string.files_running
                        DeviceTaskStatus.SUCCEEDED -> R.string.files_succeeded
                        DeviceTaskStatus.FAILED -> R.string.files_failed
                        DeviceTaskStatus.CANCELLED -> R.string.files_cancelled
                    }), color = TextMuted, fontSize = 12.sp)
                    if (task.bytes > 0) Text(Formatter.formatFileSize(context, task.bytes), fontSize = 12.sp, color = TextMuted)
                    task.error?.let { Text(it, color = Danger, fontSize = 12.sp, maxLines = 3) }
                    if (task.status == DeviceTaskStatus.RUNNING) TextButton(onClick = { container.tasks.cancel(task.id) }) { Text(stringResource(R.string.files_cancel)) }
                }
            }
        } },
        confirmButton = { TextButton(onClick = { showTransfers = false }) { Text(stringResource(R.string.action_close)) } },
    )

    sharedConfirmation?.let { (request, selection) ->
        AlertDialog(
            onDismissRequest = { sharedConfirmation = null },
            title = { Text(stringResource(R.string.share_confirm_upload)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(selection.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.share_target, selection.binding.device.displayName), fontSize = 14.sp)
                    Text(stringResource(R.string.share_folder, selection.directory), fontSize = 13.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    sharedConfirmation = null
                    val latest = currentSharedUpload.value
                    val valid = latest != null && latest.id == request.id && latest.uri == request.uri && latest.name == request.name &&
                        latest.targetKey == selection.binding.key && !latest.inProgress && current(selection.binding) &&
                        sameDirectory(currentDirectory.value?.path, selection.directory)
                    if (!valid) showFailure(selection.binding, IllegalStateException(resources.getString(R.string.share_upload_target_changed)))
                    else onSharedUploadStart(request.id)?.let { attempt ->
                        upload(selection.copy(shareAttempt = attempt), FileConflict.FAIL)
                    }
                }) { Text(stringResource(R.string.files_upload)) }
            },
            dismissButton = { TextButton(onClick = { sharedConfirmation = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    selected?.takeIf { current(it.binding) }?.let { selection ->
        val file = selection.file
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { selected = null },
            containerColor = app.tela.ui.theme.Surface,
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                FileEntryIcon(file.directory)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(file.name, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.files_target, selection.binding.device.displayName), color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
                androidx.compose.material3.IconButton(onClick = { selected = null }) {
                    Icon(TelaIcons.Close, stringResource(R.string.action_close), tint = TextMuted)
                }
            }
            Text(file.path, color = TextMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp))
            HorizontalDivider(color = app.tela.ui.theme.Line)
            if (file.directory && file.readable) FileMenuAction(TelaIcons.ChevronRight, stringResource(R.string.files_open_folder)) {
                selected = null
                load(file.path)
            }
            if (!file.directory && file.readable) FileMenuAction(TelaIcons.ChevronDown, stringResource(R.string.files_download)) {
                pendingDownload = DownloadSelection(selection.binding, file)
                selected = null
                downloadPicker.launch(file.name)
            }
            if (directory?.writable == true && !file.directory) FileMenuAction(TelaIcons.Keyboard, stringResource(R.string.files_rename)) {
                selected = null
                naming = NameOperation(file)
            }
            if (directory?.writable == true) {
                HorizontalDivider(color = app.tela.ui.theme.Line, modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp))
                FileMenuAction(TelaIcons.Trash, stringResource(R.string.files_delete), destructive = true) {
                    selected = null
                    deleting = selection
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
    naming?.let { operation ->
        var name by remember(operation) { mutableStateOf(operation.file?.name.orEmpty()) }
        val valid = runCatching { TvFilePaths.name(name) }.isSuccess
        AlertDialog(onDismissRequest = { naming = null }, title = { Text(stringResource(if (operation.file == null) R.string.files_new_folder else R.string.files_rename)) },
            text = { Column {
                Text(stringResource(if (operation.file == null) R.string.files_mkdir_body else R.string.files_rename_body, binding?.device?.displayName.orEmpty()), fontSize = 14.sp)
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text(stringResource(R.string.files_name)) }, isError = name.isNotEmpty() && !valid)
            } }, confirmButton = { TextButton(enabled = valid, onClick = {
                val target = binding ?: return@TextButton
                val path = directory?.path ?: return@TextButton
                naming = null
                operationScope.launch {
                    owner.markBrowserChanged(path)
                    try {
                        if (operation.file == null) container.files.mkdir(target, path, name) else container.files.rename(target, operation.file, name)
                        owner.markBrowserChanged(path)
                        if (current(target) && sameDirectory(owner.attemptedPath.value, path)) load(path, force = true)
                    } catch (cancelled: CancellationException) {
                        owner.markBrowserChanged(path)
                        throw cancelled
                    } catch (failure: Exception) {
                        owner.markBrowserChanged(path)
                        showFailure(target, failure)
                    }
                }
            }) { Text(stringResource(R.string.files_confirm)) } }, dismissButton = { TextButton(onClick = { naming = null }) { Text(stringResource(R.string.files_cancel)) } })
    }
    deleting?.takeIf { current(it.binding) }?.let { selection ->
        val file = selection.file
        AlertDialog(
            onDismissRequest = { deleting = null },
            icon = { Icon(TelaIcons.Trash, null, tint = Danger) },
            title = { Text(stringResource(if (file.directory) R.string.files_delete_folder_title else R.string.files_delete_title)) },
            text = {
                Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.fillMaxWidth().background(app.tela.ui.theme.SurfaceDeep, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(14.dp)) {
                        Text(file.name, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.files_target, selection.binding.device.displayName), color = TextMuted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                        Text(file.path, color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                    Text(stringResource(if (file.directory) R.string.files_delete_folder_body else R.string.files_delete_body), fontSize = 14.sp)
                }
            },
            confirmButton = {
                Button(
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White),
                    onClick = {
                        val target = selection.binding
                        if (!current(target) || !sameDirectory(currentDirectory.value?.path, selection.directory)) {
                            deleting = null
                            return@Button
                        }
                        deleting = null
                        operationScope.launch {
                            owner.markBrowserChanged(selection.directory)
                            if (file.directory) owner.invalidateDirectory(file.path, descendants = true)
                            try {
                                container.files.remove(target, file)
                                owner.markBrowserChanged(selection.directory)
                                owner.invalidateDirectory(file.path, descendants = true)
                                val shown = owner.directory.value
                                val fallback = fileDirectoryAfterRemoval(shown?.path ?: owner.attemptedPath.value, file, selection.directory)
                                if (fallback != null) {
                                    owner.directory.value = null
                                    owner.attemptedPath.value = fallback
                                    owner.error.value = null
                                    owner.needsRefresh = true
                                    if (current(target)) load(fallback, force = true)
                                } else if (container.files.matches(target) && shown != null && sameDirectory(shown.path, selection.directory)) {
                                    owner.directory.value = shown.copy(entries = shown.entries.filterNot { sameDirectory(it.path, file.path) })
                                    owner.needsRefresh = false
                                    owner.rememberBrowser()
                                } else owner.markBrowserChanged(selection.directory)
                                if (current(target)) scope.launch { snackbar.showSnackbar(resources.getString(R.string.files_deleted, file.name)) }
                            } catch (cancelled: CancellationException) {
                                owner.markBrowserChanged(selection.directory)
                                if (file.directory) owner.invalidateDirectory(file.path, descendants = true)
                                throw cancelled
                            } catch (failure: Exception) {
                                owner.markBrowserChanged(selection.directory)
                                if (file.directory) owner.invalidateDirectory(file.path, descendants = true)
                                showFailure(target, failure)
                            }
                        }
                    },
                ) { Text(stringResource(R.string.files_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.files_cancel)) } },
        )
    }
    conflict?.takeIf { current(it.binding) }?.let { selection ->
        AlertDialog(onDismissRequest = { finishSharedUpload(selection, false); conflict = null }, title = { Text(stringResource(R.string.files_conflict_title, selection.name)) },
            text = { Text(stringResource(R.string.files_conflict_body, selection.binding.device.displayName)) },
            confirmButton = { TextButton(onClick = { conflict = null; upload(selection, FileConflict.KEEP_BOTH) }) { Text(stringResource(R.string.files_keep_both)) } },
            dismissButton = { Row {
                TextButton(onClick = { conflict = null; replacing = selection }) { Text(stringResource(R.string.files_replace), color = Danger) }
                TextButton(onClick = { finishSharedUpload(selection, false); conflict = null }) { Text(stringResource(R.string.files_cancel)) }
            } })
    }
    replacing?.takeIf { current(it.binding) }?.let { selection ->
        AlertDialog(onDismissRequest = { finishSharedUpload(selection, false); replacing = null }, title = { Text(stringResource(R.string.files_replace_title, selection.name, selection.binding.device.displayName)) },
            text = { Text(stringResource(R.string.files_replace_body)) }, confirmButton = { TextButton(onClick = { replacing = null; upload(selection, FileConflict.REPLACE) }) { Text(stringResource(R.string.files_replace), color = Danger) } },
            dismissButton = { TextButton(onClick = { finishSharedUpload(selection, false); replacing = null }) { Text(stringResource(R.string.files_cancel)) } })
    }
}
