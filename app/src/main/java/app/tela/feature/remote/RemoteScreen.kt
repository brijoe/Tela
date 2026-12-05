package app.tela.feature.remote

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tela.AppContainer
import app.tela.R
import app.tela.core.data.RemoteKey
import app.tela.core.data.supportedTvText
import app.tela.core.model.ConnState
import app.tela.feature.cast.CastViewModel
import app.tela.feature.cast.PreviewPhase
import app.tela.feature.cast.VideoPreview
import app.tela.ui.HapticTap
import app.tela.ui.LocalHapticsEnabled
import app.tela.ui.StatusDot
import app.tela.ui.TelaIcons
import app.tela.ui.telaViewModel
import app.tela.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class RemoteViewModel(private val container: AppContainer) : ViewModel() {
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private val binding = container.session.binding()
    fun key(code: Int) { viewModelScope.launch { sendKey(code) } }

    suspend fun sendKey(code: Int) {
        try { container.repository.key(code, binding) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { _error.value = failure.message ?: failure.javaClass.simpleName }
    }

    fun dismissError() { _error.value = null }

    fun text(value: String) {
        viewModelScope.launch {
            try { container.repository.text(value, binding) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { _error.value = failure.message ?: failure.javaClass.simpleName }
        }
    }
}

@Composable
fun RemoteScreen(
    container: AppContainer,
    onOpenSettings: () -> Unit,
    onImmersiveChange: (Boolean) -> Unit,
    onChooseDevice: () -> Unit = {},
) {
    val vm = telaViewModel { RemoteViewModel(container) }
    val preview = telaViewModel { CastViewModel(container) }
    val video by preview.ui.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val preparation by container.helpers.preparation.collectAsStateWithLifecycle()
    val sessionState by container.session.state.collectAsStateWithLifecycle()
    val keyFallback = preparation.phase == app.tela.core.data.HelperPhase.READY && preparation.error != null
    var showKeyboard by remember { mutableStateOf(false) }
    var showNotice by remember { mutableStateOf(false) }
    var previewExpanded by rememberSaveable { mutableStateOf(false) }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    val activity = LocalContext.current.findActivity()
    val originalOrientation = remember(activity) { activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }

    DisposableEffect(Unit) {
        onDispose {
            preview.disable()
            onImmersiveChange(false)
        }
    }
    DisposableEffect(fullscreen, activity) {
        if (fullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            activity?.window?.let { window ->
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
        onDispose {
            if (fullscreen) {
                activity?.requestedOrientation = originalOrientation
                activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.systemBars()) }
            }
        }
    }
    BackHandler(enabled = fullscreen) { fullscreen = false }

    fun enablePreview() {
        previewExpanded = true
        preview.enable()
    }
    LaunchedEffect(video.phase) {
        if (video.phase == PreviewPhase.OFF) {
            previewExpanded = false
            fullscreen = false
        }
    }

    LaunchedEffect(error) { if (error != null) showNotice = true }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, preview) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) preview.disable()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    Column(Modifier.fillMaxSize()) {
        app.tela.ui.PageHeader(
            title = stringResource(R.string.tab_remote),
            deviceName = (sessionState as? ConnState.Connected)?.device?.displayName,
            onChooseDevice = onChooseDevice,
        ) {
            if (error != null || keyFallback) app.tela.ui.HeaderAction(
                TelaIcons.Info, stringResource(R.string.remote_notice), onClick = { showNotice = true },
            )
            app.tela.ui.HeaderAction(TelaIcons.Settings, stringResource(R.string.tab_settings), onClick = onOpenSettings)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val layout = remoteLayout(maxWidth.value, maxHeight.value, previewExpanded, fontScale)
            LaunchedEffect(fullscreen, layout.landscape) { onImmersiveChange(fullscreen || layout.landscape) }
            if (layout.landscape) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        if (previewExpanded) {
                            VideoPreview(container, Modifier.width(layout.previewWidth.dp), fullscreen) { fullscreen = !fullscreen }
                        } else {
                            RemotePad(vm, layout.padDiameter)
                        }
                    }
                    Column(
                        Modifier.width(layout.controlWidth.dp).fillMaxHeight()
                            .then(if (layout.fits) Modifier else Modifier.verticalScroll(rememberScrollState()))
                            .padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.SpaceEvenly,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (previewExpanded) RemotePad(vm, layout.padDiameter)
                        else PreviewEnableCard { enablePreview() }
                        NavigationKeys(vm, height = layout.navigationHeight)
                        UtilityKeys(vm, rowHeight = layout.utilityRowHeight) { showKeyboard = true }
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxSize()
                        .then(if (layout.fits) Modifier else Modifier.verticalScroll(rememberScrollState())),
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(layout.previewHeight.dp).padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (previewExpanded && layout.inlineAvailable) {
                            VideoPreview(container, Modifier.width(layout.previewWidth.dp), fullscreen) { fullscreen = !fullscreen }
                        } else {
                            PreviewEnableCard(
                                label = if (layout.inlineAvailable) R.string.preview_enable else R.string.preview_compact_fullscreen,
                            ) {
                                if (!layout.inlineAvailable) fullscreen = true
                                enablePreview()
                            }
                        }
                    }
                    Column(
                        Modifier.fillMaxWidth().height(layout.controlsHeight.coerceAtLeast(0f).dp)
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.SpaceEvenly,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        RemotePad(vm, layout.padDiameter)
                        NavigationKeys(vm, height = layout.navigationHeight)
                        UtilityKeys(vm, rowHeight = layout.utilityRowHeight) { showKeyboard = true }
                    }
                }
            }
        }
    }
    if (showNotice) AlertDialog(
        onDismissRequest = { showNotice = false; vm.dismissError() },
        title = { Text(stringResource(R.string.remote_notice)) },
        text = {
            Text(if (error != null) stringResource(R.string.action_failed, error.orEmpty()) else stringResource(R.string.helpers_key_fallback))
        },
        confirmButton = { TextButton(onClick = { showNotice = false; vm.dismissError() }) { Text(stringResource(R.string.action_close)) } },
        containerColor = Surface,
    )
    if (showKeyboard) {
        KeyboardDialog(onDismiss = { showKeyboard = false }) { value ->
            vm.text(value)
            showKeyboard = false
        }
    }
}

@Composable
private fun PreviewEnableCard(label: Int = R.string.preview_enable, onEnable: () -> Unit) {
    TextButton(
        onClick = onEnable,
        modifier = Modifier.heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Icon(TelaIcons.Tv, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(label), fontSize = 12.sp)
    }
}

@Composable
private fun RemotePad(vm: RemoteViewModel, diameter: Float) {
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val firstPress = { if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    Box(
        Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Dpad(
            diameter = diameter,
            onUp = { vm.sendKey(RemoteKey.UP) }, onDown = { vm.sendKey(RemoteKey.DOWN) },
            onLeft = { vm.sendKey(RemoteKey.LEFT) }, onRight = { vm.sendKey(RemoteKey.RIGHT) },
            onOk = { vm.key(RemoteKey.CENTER) }, onFirstPress = firstPress,
        )
    }
}

@Composable
private fun Dpad(
    diameter: Float,
    onUp: suspend () -> Unit, onDown: suspend () -> Unit,
    onLeft: suspend () -> Unit, onRight: suspend () -> Unit,
    onOk: () -> Unit, onFirstPress: () -> Unit,
) {
    val keySize = (diameter * 0.28f).coerceAtLeast(48f).dp
    Box(
        Modifier.size(diameter.dp).clip(CircleShape)
            .background(Brush.radialGradient(listOf(Color(0xFF253149), Color(0xFF121927))))
            .border(1.dp, Color(0x14FFFFFF), CircleShape),
    ) {
        KeyTouch(stringResource(R.string.remote_up), onUp, onFirstPress, Modifier.align(Alignment.TopCenter).size(keySize)) {
            Icon(TelaIcons.ChevronUp, null, Modifier.size(23.dp), tint = Color(0xFFB1BFD7))
        }
        KeyTouch(stringResource(R.string.remote_down), onDown, onFirstPress, Modifier.align(Alignment.BottomCenter).size(keySize)) {
            Icon(TelaIcons.ChevronDown, null, Modifier.size(23.dp), tint = Color(0xFFB1BFD7))
        }
        KeyTouch(stringResource(R.string.remote_left), onLeft, onFirstPress, Modifier.align(Alignment.CenterStart).size(keySize)) {
            Icon(TelaIcons.ChevronLeft, null, Modifier.size(23.dp), tint = Color(0xFFB1BFD7))
        }
        KeyTouch(stringResource(R.string.remote_right), onRight, onFirstPress, Modifier.align(Alignment.CenterEnd).size(keySize)) {
            Icon(TelaIcons.ChevronRight, null, Modifier.size(23.dp), tint = Color(0xFFB1BFD7))
        }
        HapticTap(Modifier.align(Alignment.Center), onClick = onOk) {
            Box(
                Modifier.size((diameter * 0.36f).coerceAtLeast(64f).dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(0xFF415178), Color(0xFF27324C))))
                    .border(1.dp, Color(0x558EABFF), CircleShape), contentAlignment = Alignment.Center,
            ) { Icon(TelaIcons.Check, stringResource(R.string.remote_ok), Modifier.size(28.dp), tint = Color(0xFFE6EDFF)) }
        }
    }
}

@Composable
private fun KeyTouch(
    label: String, onKey: suspend () -> Unit, onFirstPress: () -> Unit,
    modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val currentKey by rememberUpdatedState(onKey)
    val currentFeedback by rememberUpdatedState(onFirstPress)
    val scope = rememberCoroutineScope()
    Box(
        modifier.clip(CircleShape).background(if (pressed) Color(0x1F9CB0FF) else Color.Transparent).semantics {
            contentDescription = label
            onClick { currentFeedback(); scope.launch { currentKey() }; true }
        }.pointerInput(Unit) {
            detectTapGestures(onPress = {
                currentFeedback()
                pressed = true
                val first = scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { currentKey() }
                val repeating = scope.launch {
                    delay(320)
                    first.join()
                    while (true) { currentKey(); delay(90) }
                }
                try { tryAwaitRelease() } finally {
                    pressed = false
                    repeating.cancel()
                }
            })
        }, contentAlignment = Alignment.Center, content = content,
    )
}

@Composable
private fun NavigationKeys(vm: RemoteViewModel, height: Float = 48f) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NavKey(TelaIcons.Back, stringResource(R.string.remote_back), Modifier.weight(1f), height) { vm.key(RemoteKey.BACK) }
        NavKey(TelaIcons.Home, stringResource(R.string.remote_home), Modifier.weight(1f), height) { vm.key(RemoteKey.HOME) }
        NavKey(TelaIcons.Menu, stringResource(R.string.remote_menu), Modifier.weight(1f), height) { vm.key(RemoteKey.MENU) }
    }
}

@Composable
private fun NavKey(icon: ImageVector, label: String, modifier: Modifier, height: Float, onClick: () -> Unit) {
    HapticTap(modifier, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(15.dp))
                .background(Color(0xFF192130)).border(1.dp, Line, RoundedCornerShape(15.dp)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Icon(icon, label, Modifier.size(23.dp), tint = Color(0xFFBCC8DC))
        }
    }
}

@Composable
private fun UtilityKeys(vm: RemoteViewModel, rowHeight: Float = 48f, onKeyboard: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (remoteUtilityCompact(maxWidth.value, androidx.compose.ui.platform.LocalDensity.current.fontScale)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                VolumeBar(vm, Modifier.fillMaxWidth(), rowHeight)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UtilityKey(TelaIcons.Power, stringResource(R.string.remote_power), Modifier.weight(1f), Color(0xFFCD928B), height = rowHeight) { vm.key(RemoteKey.POWER) }
                    UtilityKey(TelaIcons.Keyboard, stringResource(R.string.remote_keyboard), Modifier.weight(1f), height = rowHeight, onClick = onKeyboard)
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                UtilityKey(TelaIcons.Power, stringResource(R.string.remote_power), Modifier.width(60.dp), Color(0xFFCD928B), height = rowHeight) { vm.key(RemoteKey.POWER) }
                VolumeBar(vm, Modifier.weight(1f), rowHeight)
                UtilityKey(TelaIcons.Keyboard, stringResource(R.string.remote_keyboard), Modifier.width(60.dp), height = rowHeight, onClick = onKeyboard)
            }
        }
    }
}

@Composable
private fun VolumeBar(vm: RemoteViewModel, modifier: Modifier, height: Float) {
    val haptic = LocalHapticFeedback.current
    val enabled = LocalHapticsEnabled.current
    val feedback = { if (enabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    Row(
        modifier.height(height.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xFF171F2E))
            .border(1.dp, Line, RoundedCornerShape(24.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KeyTouch(stringResource(R.string.remote_volume_down), { vm.sendKey(RemoteKey.VOLUME_DOWN) }, feedback, Modifier.weight(1f).height(height.dp)) {
            Icon(TelaIcons.Minus, null, Modifier.size(20.dp), tint = TextPrimary)
        }
        HapticTap(Modifier.weight(1f), onClick = { vm.key(RemoteKey.MUTE) }) {
            Box(Modifier.fillMaxWidth().height(height.dp), contentAlignment = Alignment.Center) {
                Icon(TelaIcons.Mute, stringResource(R.string.remote_mute), Modifier.size(19.dp), tint = Color(0xFF7A9AAB))
            }
        }
        KeyTouch(stringResource(R.string.remote_volume_up), { vm.sendKey(RemoteKey.VOLUME_UP) }, feedback, Modifier.weight(1f).height(height.dp)) {
            Icon(TelaIcons.Plus, null, Modifier.size(20.dp), tint = TextPrimary)
        }
    }
}

@Composable
private fun UtilityKey(icon: ImageVector, label: String, modifier: Modifier, tint: Color = TextMuted, height: Float = 48f, onClick: () -> Unit) {
    HapticTap(modifier, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(13.dp)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Icon(icon, label, Modifier.size(22.dp), tint = tint)
        }
    }
}

@Composable
private fun KeyboardDialog(onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.remote_text_title)) },
        text = {
            OutlinedTextField(
                value = value, onValueChange = { value = it }, singleLine = true,
                placeholder = { Text(stringResource(R.string.remote_text_hint)) },
                supportingText = { Text(stringResource(R.string.text_ascii_hint)) },
                isError = value.isNotEmpty() && !supportedTvText(value),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSend(value) }, enabled = supportedTvText(value)) { Text(stringResource(R.string.action_send)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        containerColor = Surface,
    )
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
