package app.tela.feature.cast

import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tela.AppContainer
import app.tela.R
import app.tela.core.model.AppSettings
import app.tela.core.model.CastQuality
import app.tela.ui.TelaIcons
import app.tela.ui.telaViewModel
import app.tela.ui.theme.Line
import app.tela.ui.theme.Surface
import app.tela.ui.theme.TextMuted
import app.tela.ui.theme.TextPrimary
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class CastViewModel(private val container: AppContainer) : ViewModel() {
    private val binding = container.session.binding()
    private var controller: CastController? = null
    private val surfaces = PreviewSurfaceOwnership<Surface>()
    private var surfaceWait: Job? = null
    private var surfaceWaitGeneration = 0L
    private var captureGeneration = 0L
    private val _ui = MutableStateFlow(CastUi())
    val ui = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(container.settings.settings, container.devicePreferences.preferences) { settings, devices ->
                devices[binding.device.id]?.quality ?: settings.quality
            }.collect { quality ->
                if (!_ui.value.requested) _ui.update { it.copy(quality = normalizedQuality(quality)) }
            }
        }
    }

    fun enable() {
        if (_ui.value.requested) return
        _ui.update { it.copy(phase = PreviewPhase.STARTING, error = null, recoveringSurface = false) }
        startIfRequested()
    }

    fun disable() {
        closeController()
        _ui.update { it.copy(phase = PreviewPhase.OFF, error = null, recoveringSurface = false) }
    }

    fun retry() {
        closeController()
        _ui.update { it.copy(phase = PreviewPhase.STARTING, error = null, recoveringSurface = false) }
        startIfRequested()
    }

    fun stop() = disable()

    fun setQuality(quality: CastQuality) {
        val normalized = normalizedQuality(quality)
        if (_ui.value.quality == normalized) return
        val requested = _ui.value.requested
        closeController()
        _ui.update {
            it.copy(quality = normalized, phase = if (requested) PreviewPhase.STARTING else it.phase, recoveringSurface = false)
        }
        viewModelScope.launch { container.devicePreferences.setQuality(binding.device.id, normalized) }
        if (requested) startIfRequested()
    }

    fun newRenderer(): Long = surfaces.newRenderer()

    fun attachSurface(renderer: Long, surface: Surface): Boolean {
        if (!surface.isValid) return false
        when (surfaces.attach(renderer, surface)) {
            SurfaceAttachment.IGNORED -> return false
            SurfaceAttachment.SAME -> Unit // Size/position changes keep the stream and the last rendered buffer.
            SurfaceAttachment.CHANGED -> {
                val recovering = controller != null || _ui.value.recoveringSurface
                closeController()
                _ui.update { it.detached(recovering) }
            }
        }
        startIfRequested()
        return true
    }

    fun detachSurface(renderer: Long, surface: Surface) {
        if (!surfaces.detach(renderer, surface)) return
        val recovering = controller != null || _ui.value.recoveringSurface
        closeController()
        _ui.update { it.detached(recovering) }
        if (_ui.value.requested) awaitSurface()
    }

    fun surfaceResized(renderer: Long, surface: Surface, width: Int, height: Int): PreviewBufferProbe? {
        val revision = surfaces.resized(renderer, surface, width, height) ?: return null
        if (!_ui.value.requested || !_ui.value.casting || controller == null) return null
        return PreviewBufferProbe(revision, captureGeneration)
    }

    fun canProbeSurface(renderer: Long, surface: Surface, probe: PreviewBufferProbe): Boolean =
        _ui.value.requested && _ui.value.casting && controller != null &&
            probe.isCurrent(surfaces.revision, captureGeneration) &&
            surfaces.owns(renderer, surface) && surface.isValid

    fun recoverEmptySurface(renderer: Long, surface: Surface, probe: PreviewBufferProbe) {
        if (!canProbeSurface(renderer, surface, probe) ||
            !surfaces.claimEmptyBufferRecovery(renderer, surface, probe.surfaceRevision)) return
        closeController()
        _ui.update { it.detached(recoveringSurface = true) }
        startIfRequested()
    }

    fun releaseRenderer(renderer: Long) {
        if (!surfaces.release(renderer)) return
        closeController()
        _ui.update { it.detached() }
    }

    private fun startIfRequested() {
        if (!_ui.value.requested || controller != null || !container.session.matches(binding)) return
        val surface = surfaces.surface
        if (surface == null || !surface.isValid) {
            awaitSurface()
            return
        }
        cancelSurfaceWait()
        val renderer = surfaces.renderer
        val candidate = CastController(container.helpers, container.session)
        captureGeneration++
        controller = candidate
        _ui.update { it.copy(phase = PreviewPhase.STARTING, error = null) }
        try {
            candidate.start(
                scope = viewModelScope,
                surface = surface,
                quality = _ui.value.quality,
                onFirstFrame = {
                    if (controller === candidate && surfaces.owns(renderer, surface) && _ui.value.requested) {
                        _ui.update { it.copy(phase = PreviewPhase.LIVE, error = null, recoveringSurface = false) }
                    }
                },
                onError = { error ->
                    if (controller === candidate && surfaces.owns(renderer, surface)) {
                        controller = null
                        candidate.stop()
                        _ui.update { it.copy(phase = PreviewPhase.INTERRUPTED, error = error, recoveringSurface = false) }
                    }
                },
            )
        } catch (error: Exception) {
            if (controller === candidate) {
                controller = null
                candidate.stop()
                _ui.update { it.copy(phase = PreviewPhase.INTERRUPTED, error = app.tela.core.adb.proxyFailureDetails(error), recoveringSurface = false) }
            }
        }
    }

    private fun awaitSurface() {
        if (surfaceWait?.isActive == true) return
        val generation = ++surfaceWaitGeneration
        surfaceWait = viewModelScope.launch {
            delay(25_000)
            if (generation == surfaceWaitGeneration && _ui.value.requested && surfaces.surface?.isValid != true && controller == null) {
                _ui.update { it.copy(
                    phase = PreviewPhase.INTERRUPTED,
                    error = container.appContext.getString(R.string.cast_surface_unavailable),
                    recoveringSurface = false,
                ) }
            }
        }
    }

    private fun cancelSurfaceWait() {
        surfaceWaitGeneration++
        surfaceWait?.cancel()
        surfaceWait = null
    }

    private fun closeController() {
        cancelSurfaceWait()
        captureGeneration++
        val old = controller
        controller = null
        old?.stop()
    }

    override fun onCleared() {
        surfaces.close()
        closeController()
    }

    private fun normalizedQuality(quality: CastQuality) =
        if (quality == CastQuality.AUTO) CastQuality.P720 else quality
}

@Composable
internal fun VideoPreview(
    container: AppContainer,
    modifier: Modifier = Modifier,
    fullscreen: Boolean = false,
    onFullscreenToggle: () -> Unit,
) {
    val vm = telaViewModel { CastViewModel(container) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val rootView = LocalView.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var qualityMenu by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var boundSurface by remember { mutableStateOf<Surface?>(null) }
    var surfaceView by remember { mutableStateOf<SurfaceView?>(null) }
    val renderer = remember(vm) { vm.newRenderer() }

    DisposableEffect(ui.requested, settings.keepAwake, rootView) {
        val previous = rootView.keepScreenOn
        rootView.keepScreenOn = ui.requested && settings.keepAwake
        onDispose { rootView.keepScreenOn = previous }
    }
    DisposableEffect(lifecycleOwner, vm) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) vm.disable()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(vm, renderer) {
        onDispose { vm.releaseRenderer(renderer) }
    }

    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Surface)
            .border(1.dp, Line, RoundedCornerShape(18.dp)),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    SurfaceView(ctx).apply {
                        val outputView = this
                        surfaceView = this
                        holder.addCallback(object : SurfaceHolder.Callback {
                            private var ownedSurface: Surface? = null

                            private fun attach(surface: Surface) {
                                if (vm.attachSurface(renderer, surface)) {
                                    ownedSurface = surface
                                    boundSurface = surface
                                }
                            }

                            override fun surfaceCreated(holder: SurfaceHolder) {
                                attach(holder.surface)
                            }

                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                                val surface = holder.surface
                                if (surface.isValid && ownedSurface !== surface) attach(surface)
                                val probe = vm.surfaceResized(renderer, surface, width, height) ?: return
                                probeSurfaceBuffer(
                                    outputView,
                                    stillCurrent = { vm.canProbeSurface(renderer, surface, probe) },
                                    onEmpty = { vm.recoverEmptySurface(renderer, surface, probe) },
                                )
                            }

                            override fun surfaceDestroyed(holder: SurfaceHolder) {
                                val surface = ownedSurface ?: return
                                ownedSurface = null
                                vm.detachSurface(renderer, surface)
                                if (boundSurface === surface) boundSurface = null
                            }
                        })
                    }
                },
            )
            if (!ui.casting) {
                Column(
                    Modifier.fillMaxSize().background(Color(0xFF101824)).padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    when (ui.phase) {
                        PreviewPhase.OFF -> {
                            Icon(TelaIcons.Tv, null, tint = TextMuted, modifier = Modifier.size(26.dp))
                            Text(stringResource(R.string.preview_off_title), color = TextPrimary, fontSize = 13.sp)
                            Text(stringResource(R.string.preview_off_body), color = TextMuted, fontSize = 10.sp)
                            TextButton(onClick = vm::enable) { Text(stringResource(R.string.preview_enable)) }
                        }
                        PreviewPhase.STARTING -> {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            Text(stringResource(if (ui.recoveringSurface) R.string.cast_restoring_picture else R.string.cast_starting), color = TextPrimary, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                        }
                        PreviewPhase.INTERRUPTED -> {
                            Text(stringResource(R.string.preview_interrupted_title), color = TextPrimary, fontSize = 13.sp)
                            Text(stringResource(R.string.preview_interrupted_body), color = TextMuted, fontSize = 10.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = vm::retry) { Text(stringResource(R.string.preview_retry)) }
                                if (!ui.error.isNullOrBlank()) {
                                    TextButton(onClick = { details = true }) { Text(stringResource(R.string.preview_details)) }
                                }
                            }
                        }
                        PreviewPhase.LIVE -> Unit
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(48.dp).padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(5.dp).clip(CircleShape).background(
                    when (ui.phase) {
                        PreviewPhase.LIVE -> Color(0xFF75DBBC)
                        PreviewPhase.INTERRUPTED -> Color(0xFFD5AC6C)
                        else -> TextMuted
                    },
                ),
            )
            Text(
                stringResource(
                    when (ui.phase) {
                        PreviewPhase.OFF -> R.string.preview_off_title
                        PreviewPhase.STARTING -> if (ui.recoveringSurface) R.string.cast_restoring_picture else R.string.cast_starting
                        PreviewPhase.LIVE -> R.string.preview_label
                        PreviewPhase.INTERRUPTED -> R.string.preview_interrupted_title
                    },
                ),
                color = TextMuted,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 6.dp),
            )
            Box {
                TextButton(
                    onClick = { qualityMenu = true },
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp),
                ) {
                    Text(if (ui.quality == CastQuality.P1080) "1080p" else "720p", fontSize = 10.sp)
                }
                DropdownMenu(expanded = qualityMenu, onDismissRequest = { qualityMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cast_quality) + " · 720p") },
                        onClick = { qualityMenu = false; vm.setQuality(CastQuality.P720) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cast_quality) + " · 1080p") },
                        onClick = { qualityMenu = false; vm.setQuality(CastQuality.P1080) },
                    )
                }
            }
            IconButton(onClick = onFullscreenToggle, modifier = Modifier.size(48.dp)) {
                Icon(
                    if (fullscreen) TelaIcons.ExitFullscreen else TelaIcons.Fullscreen,
                    stringResource(if (fullscreen) R.string.preview_exit_fullscreen else R.string.preview_fullscreen),
                    tint = TextMuted,
                    modifier = Modifier.size(17.dp),
                )
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                    Icon(TelaIcons.More, stringResource(R.string.preview_more), tint = TextMuted, modifier = Modifier.size(17.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cast_snapshot)) },
                        enabled = ui.casting && boundSurface?.isValid == true,
                        onClick = {
                            menu = false
                            surfaceView?.let { view ->
                                takeSnapshot(context, view, scope) { saved ->
                                    Toast.makeText(context, if (saved) R.string.cast_snapshot_saved else R.string.snapshot_failed, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(when (ui.phase) {
                            PreviewPhase.OFF -> R.string.preview_enable
                            PreviewPhase.INTERRUPTED -> R.string.preview_retry
                            else -> R.string.preview_disable
                        })) },
                        onClick = {
                            menu = false
                            when (ui.phase) {
                                PreviewPhase.OFF -> vm.enable()
                                PreviewPhase.INTERRUPTED -> vm.retry()
                                else -> vm.disable()
                            }
                        },
                    )
                    if (ui.phase == PreviewPhase.INTERRUPTED) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.preview_disable)) },
                            onClick = { menu = false; vm.disable() },
                        )
                    }
                }
            }
        }
    }
    if (details) {
        AlertDialog(
            onDismissRequest = { details = false },
            title = { Text(stringResource(R.string.preview_details)) },
            text = { Text(ui.error.orEmpty(), modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { details = false }) { Text(stringResource(R.string.action_close)) } },
        )
    }
}

/** One check after a real, live resize. No polling, files, or background sampling. */
private fun probeSurfaceBuffer(view: SurfaceView, stillCurrent: () -> Boolean, onEmpty: () -> Unit) {
    view.postDelayed({
        if (!view.isAttachedToWindow || !stillCurrent()) return@postDelayed
        val bitmap = runCatching { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return@postDelayed
        try {
            PixelCopy.request(view, bitmap, { result ->
                bitmap.recycle()
                if (result == PixelCopy.ERROR_SOURCE_NO_DATA && view.isAttachedToWindow && stillCurrent()) onEmpty()
            }, Handler(Looper.getMainLooper()))
        } catch (_: Exception) {
            bitmap.recycle()
            // Unknown/unsupported copy errors are not evidence of an empty decoder output.
        }
    }, 200L)
}

private fun takeSnapshot(context: Context, view: SurfaceView, scope: CoroutineScope, onDone: (Boolean) -> Unit) {
    val delivered = AtomicBoolean(false)
    fun complete(result: Boolean) {
        if (delivered.compareAndSet(false, true)) onDone(result)
    }
    val bitmap = runCatching {
        check(view.width > 0 && view.height > 0 && view.holder.surface.isValid)
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    }.getOrElse { complete(false); return }
    try {
        PixelCopy.request(view, bitmap, { result ->
            if (result != PixelCopy.SUCCESS) {
                bitmap.recycle()
                complete(false)
            } else {
                scope.launch(NonCancellable) {
                    val saved = withContext(Dispatchers.IO) {
                        try { saveSnapshot(context, bitmap); true } catch (_: Exception) { false }
                        finally { bitmap.recycle() }
                    }
                    complete(saved)
                }
            }
        }, Handler(Looper.getMainLooper()))
    } catch (_: Exception) {
        bitmap.recycle()
        complete(false)
    }
}

private fun saveSnapshot(context: Context, bitmap: Bitmap) {
    val name = "Tela-${System.currentTimeMillis()}.png"
    if (android.os.Build.VERSION.SDK_INT >= 29) {
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Tela")
            put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = checkNotNull(resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            values.clear()
            values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
            check(resolver.update(uri, values, null, null) == 1)
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
    } else {
        val directory = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "snapshots").apply { mkdirs() }
        FileOutputStream(File(directory, name)).use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
