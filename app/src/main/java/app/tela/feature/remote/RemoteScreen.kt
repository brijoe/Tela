package app.tela.feature.remote

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import app.tela.core.data.TvTextPasteException
import app.tela.core.data.supportedTvText
import app.tela.core.model.ConnState
import app.tela.feature.cast.CastViewModel
import app.tela.feature.cast.PreviewPhase
import app.tela.feature.cast.VideoPreview
import app.tela.ui.RemoteControlActions
import app.tela.ui.RemoteControlPad
import app.tela.ui.RemoteNavigationKeys
import app.tela.ui.RemoteUtilityKeys
import app.tela.ui.TelaIcons
import app.tela.ui.telaViewModel
import app.tela.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class RemoteTextUi(
    val open: Boolean = false,
    val value: String = "",
    val sending: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
)

class RemoteViewModel(private val container: AppContainer) : ViewModel() {
    private val _textUi = MutableStateFlow(RemoteTextUi())
    val textUi = _textUi.asStateFlow()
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

    fun openText() { _textUi.value = _textUi.value.copy(open = true, error = null, notice = null) }

    fun dismissText() {
        if (!_textUi.value.sending) _textUi.value = _textUi.value.copy(open = false)
    }

    fun updateText(value: String) {
        if (!_textUi.value.sending) _textUi.value = _textUi.value.copy(value = value, error = null, notice = null)
    }

    fun sendText(clipboardConsent: Boolean) {
        val draft = _textUi.value
        if (draft.sending || !supportedTvText(draft.value)) return
        if (!clipboardConsent) {
            _textUi.value = draft.copy(error = container.appContext.getString(R.string.text_paste_consent_required), notice = null)
            return
        }
        _textUi.value = draft.copy(sending = true, error = null, notice = null)
        viewModelScope.launch {
            try {
                container.repository.text(draft.value, binding, clipboardConsent = true)
                _textUi.value = draft.copy(error = null, notice = container.appContext.getString(R.string.text_paste_requested))
            } catch (cancelled: CancellationException) {
                _textUi.value = draft.copy(error = container.appContext.getString(R.string.text_paste_unconfirmed), notice = null)
                throw cancelled
            } catch (failure: TvTextPasteException) {
                val message = when {
                    failure.clipboardMayHaveChanged -> R.string.text_paste_unconfirmed
                    failure.reason == "UNSUPPORTED" -> R.string.text_paste_unsupported
                    else -> R.string.text_paste_failed
                }
                _textUi.value = draft.copy(error = container.appContext.getString(message), notice = null)
            } catch (failure: Exception) {
                _textUi.value = draft.copy(error = container.appContext.getString(R.string.text_paste_unconfirmed), notice = null)
            }
        }
    }
}

private val remoteFullscreenSaver = listSaver<RemoteFullscreenState, Boolean>(
    save = { it.save() },
    restore = { RemoteFullscreenState.restore(it) },
)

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
    val textUi by vm.textUi.collectAsStateWithLifecycle()
    val preparation by container.helpers.preparation.collectAsStateWithLifecycle()
    val sessionState by container.session.state.collectAsStateWithLifecycle()
    val keyFallback = preparation.phase == app.tela.core.data.HelperPhase.READY && preparation.error != null
    val controls = RemoteControlActions(
        sendKey = vm::sendKey,
        onKey = vm::key,
        onKeyboard = vm::openText,
    )
    var showNotice by remember { mutableStateOf(false) }
    var previewExpanded by rememberSaveable { mutableStateOf(false) }
    val currentPortrait = LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
    var fullscreenState by key("remote-fullscreen-explicit-v3") {
        rememberSaveable(stateSaver = remoteFullscreenSaver) { mutableStateOf(RemoteFullscreenState()) }
    }
    val fullscreen = fullscreenState.active
    val onFullscreenButton: () -> Unit = if (fullscreen) {
        { fullscreenState = fullscreenState.exit() }
    } else {
        { fullscreenState = fullscreenState.enter(currentPortrait) }
    }
    val activity = LocalContext.current.findActivity()
    val originalOrientation by rememberSaveable {
        val requested = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        // A restored fullscreen Activity may still carry the orientation applied by the old screen.
        val inheritedFullscreen = fullscreen && requested in setOf(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR,
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
        )
        mutableIntStateOf(if (inheritedFullscreen) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else requested)
    }

    DisposableEffect(Unit) {
        onDispose {
            preview.disable()
            activity?.requestedOrientation = originalOrientation
            onImmersiveChange(false)
        }
    }
    LaunchedEffect(fullscreenState.requestedPortrait, activity) {
        fullscreenState.requestedPortrait?.let { portrait ->
            activity?.requestedOrientation = if (portrait) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
    }
    LaunchedEffect(fullscreen) { onImmersiveChange(fullscreen) }
    DisposableEffect(fullscreen, activity) {
        if (fullscreen) {
            activity?.window?.let { window ->
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
        onDispose {
            if (fullscreen) {
                activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.systemBars()) }
            }
        }
    }
    BackHandler(enabled = fullscreen) { fullscreenState = fullscreenState.exit() }

    fun enablePreview() {
        previewExpanded = true
        preview.enable()
    }
    LaunchedEffect(video.phase) {
        if (video.phase == PreviewPhase.OFF) {
            previewExpanded = false
            fullscreenState = fullscreenState.exit()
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
            val layout = remoteLayout(maxWidth.value, maxHeight.value, previewExpanded, fontScale, fullscreen = fullscreen)
            if (layout.landscape) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        if (previewExpanded) {
                            VideoPreview(
                                container, Modifier.width(layout.previewWidth.dp), fullscreen,
                                onFullscreenToggle = onFullscreenButton,
                            )
                        } else {
                            RemoteControlPad(controls, layout.padDiameter)
                        }
                    }
                    Column(
                        Modifier.width(layout.controlWidth.dp).fillMaxHeight()
                            .then(if (layout.fits) Modifier else Modifier.verticalScroll(rememberScrollState()))
                            .padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.SpaceEvenly,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (previewExpanded) RemoteControlPad(controls, layout.padDiameter)
                        else PreviewEnableCard { enablePreview() }
                        RemoteNavigationKeys(controls, height = layout.navigationHeight)
                        RemoteUtilityKeys(controls, rowHeight = layout.utilityRowHeight)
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
                            VideoPreview(
                                container, Modifier.width(layout.previewWidth.dp), fullscreen,
                                onFullscreenToggle = onFullscreenButton,
                            )
                        } else {
                            PreviewEnableCard(
                                label = if (layout.inlineAvailable) R.string.preview_enable else R.string.preview_compact_fullscreen,
                            ) {
                                if (!layout.inlineAvailable) {
                                    fullscreenState = fullscreenState.enter(currentPortrait)
                                }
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
                        RemoteControlPad(controls, layout.padDiameter)
                        RemoteNavigationKeys(controls, height = layout.navigationHeight)
                        RemoteUtilityKeys(controls, rowHeight = layout.utilityRowHeight)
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
    if (textUi.open) {
        KeyboardDialog(textUi, vm::updateText, vm::dismissText, vm::sendText)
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
        Text(stringResource(label), fontSize = 14.sp)
    }
}

@Composable
private fun KeyboardDialog(
    ui: RemoteTextUi,
    onValueChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSend: (Boolean) -> Unit,
) {
    val valid = supportedTvText(ui.value)
    AlertDialog(
        onDismissRequest = { if (!ui.sending) onDismiss() },
        title = { Text(stringResource(R.string.remote_text_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = ui.value, onValueChange = onValueChange, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !ui.sending,
                    placeholder = { Text(stringResource(R.string.remote_text_hint)) },
                    supportingText = { Text(stringResource(R.string.text_input_hint)) },
                    isError = ui.value.isNotEmpty() && !valid,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onSend = { if (valid && !ui.sending) onSend(false) },
                    ),
                )
                ui.error?.let { Text(it, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
                ui.notice?.let { Text(it, color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSend(true) }, enabled = valid && !ui.sending) {
                if (ui.sending) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(if (ui.sending) R.string.text_sending else R.string.text_paste_action))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !ui.sending) { Text(stringResource(R.string.action_cancel)) } },
        containerColor = Surface,
    )
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
