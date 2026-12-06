package app.tela.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import app.tela.AppContainer
import app.tela.MainActivity
import app.tela.R
import app.tela.core.adb.hasLocalNetworkPermission
import app.tela.core.data.RemoteKey
import app.tela.core.data.UpdateCheckResult
import app.tela.core.data.UpdateChecker
import app.tela.core.model.AppSettings
import app.tela.core.model.ConnState
import app.tela.feature.apps.AppsScreen
import app.tela.feature.connect.ConnectScreen
import app.tela.feature.devices.*
import app.tela.feature.deviceinfo.DiagnosticsScreen
import app.tela.feature.deviceinfo.TvInfoScreen
import app.tela.feature.files.FilesScreen
import app.tela.feature.remote.RemoteScreen
import app.tela.feature.settings.SettingsScreen
import app.tela.feature.share.ShareImportScreen
import app.tela.feature.share.ShareImportViewModel
import app.tela.feature.share.SharePendingBar
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val navigationSaver = listSaver<RootNavigationState, String>(
    save = { it.savedPages() },
    restore = { RootNavigationState.restore(it) },
)

@Composable
fun TelaRoot(container: AppContainer) {
    val state by container.session.state.collectAsStateWithLifecycle()
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val controlLink by container.connectionHealth.status.collectAsStateWithLifecycle()
    var navigation by rememberSaveable(stateSaver = navigationSaver) {
        mutableStateOf(RootNavigationState().let { initial ->
            val pending = container.shares.state.value
            if (pending.current != null || pending.error != null) initial.open(RootPage.SHARE) else initial
        })
    }
    var showIr by rememberSaveable { mutableStateOf(false) }
    var immersive by remember { mutableStateOf(false) }
    var autoUpdateResult by remember { mutableStateOf<UpdateCheckResult.UpdateAvailable?>(null) }
    var autoCheckHandled by rememberSaveable { mutableStateOf(false) }
    val connected = state is ConnState.Connected
    val activity = LocalActivity.current as? MainActivity
    val context = LocalContext.current
    val versionName = remember {
        runCatching {
            container.appContext.packageManager.getPackageInfo(container.appContext.packageName, 0).versionName
        }.getOrNull() ?: "—"
    }
    // Device selection and connection work outlive a TV session and Activity recreation.
    val deviceVm = telaViewModel { DevicesViewModel(container) }
    val shareVm = telaViewModel { ShareImportViewModel(container) }
    val inbox by container.shares.state.collectAsStateWithLifecycle()
    var observedShare by rememberSaveable { mutableStateOf<String?>(null) }
    val deviceUi by deviceVm.ui.collectAsStateWithLifecycle()
    var handledConnection by rememberSaveable { mutableLongStateOf(0L) }
    val scope = rememberCoroutineScope()
    val binding = remember(state) { runCatching { container.session.binding() }.getOrNull() }
    val retainedStores = telaViewModel { TvSessionStores() }
    val tvOwner = retainedStores.ownerFor(binding?.key)
    val showingConnection = navigation.page == RootPage.CONNECT || (navigation.page == RootPage.REMOTE && !connected)
    val back: () -> Unit = { navigation = navigation.back() }
    val chooseDevice: () -> Unit = {
        deviceVm.setAutoConnectAllowed(false)
        navigation = navigation.requestConnection(navigation.mainTab)
    }

    LaunchedEffect(inbox.current?.id, inbox.errorRevision) {
        val incoming = inbox.current?.id
        if (incoming != null && incoming != observedShare) {
            deviceVm.setAutoConnectAllowed(false)
            showIr = false
            navigation = navigation.open(RootPage.SHARE)
        } else if (incoming == null && inbox.error != null) {
            deviceVm.setAutoConnectAllowed(false)
            showIr = false
            navigation = navigation.open(RootPage.SHARE)
        }
        observedShare = incoming
    }
    val shareWorkflow = navigation.page == RootPage.SHARE ||
        (navigation.page == RootPage.FILES && inbox.upload != null)

    // Consume completion with the current navigation, never a callback retained by an old Activity.
    LaunchedEffect(deviceUi.connectionRevision) {
        if (handledConnection != deviceUi.connectionRevision) {
            if (deviceUi.connectionRevision > 0) navigation = navigation.connectionReady()
            handledConnection = deviceUi.connectionRevision
        }
    }
    // Daily update check: run once per process start, silently, only when enabled and not yet done today.
    LaunchedEffect(Unit) {
        if (autoCheckHandled) return@LaunchedEffect
        autoCheckHandled = true
        val current = container.settings.settings.first()
        if (!current.autoUpdateCheck) return@LaunchedEffect
        val today = LocalDate.now().toString()
        if (current.lastAutoCheckDate == today) return@LaunchedEffect
        container.settings.markAutoCheckedToday(today)
        val outcome = withContext(Dispatchers.IO) { UpdateChecker.check(versionName) }
        if (outcome is UpdateCheckResult.UpdateAvailable) {
            autoUpdateResult = outcome
        }
    }
    DisposableEffect(binding?.key, settings.volumeKeys, showIr, showingConnection, shareWorkflow) {
        activity?.volumeHandler = { up ->
            val target = binding
            if (target != null && settings.volumeKeys && !showIr && !showingConnection && !shareWorkflow && container.session.matches(target)) {
                scope.launch { runCatching { container.repository.key(if (up) RemoteKey.VOLUME_UP else RemoteKey.VOLUME_DOWN, target) } }
                true
            } else false
        }
        onDispose { activity?.volumeHandler = null }
    }
    BackHandler(enabled = navigation.page != RootPage.REMOTE && !showIr, onBack = back)
    CompositionLocalProvider(LocalHapticsEnabled provides settings.haptics) {
        if (showIr) {
            BackHandler { showIr = false }
            app.tela.feature.ir.IrRemoteScreen(onBack = { showIr = false })
        } else {
            TelaBackground {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    Box(Modifier.weight(1f)) {
                        when {
                            showingConnection -> ConnectScreen(
                                container = container,
                                devicesVm = deviceVm,
                                onConnect = { device ->
                                    navigation = navigation.prepareConnection(navigation.connectionTarget ?: navigation.mainTab)
                                    deviceVm.connect(device)
                                },
                                onOpenIr = { showIr = true },
                                onBack = if (navigation.page == RootPage.CONNECT) back else null,
                                allowAutoConnect = navigation.page == RootPage.REMOTE,
                            )
                            navigation.page == RootPage.SHARE -> ShareImportScreen(
                                container, shareVm,
                                onChooseDevice = {
                                    deviceVm.setAutoConnectAllowed(false)
                                    navigation = navigation.requestConnection(RootPage.SHARE)
                                },
                                onChooseDirectory = { navigation = navigation.open(RootPage.FILES) },
                                onBack = back,
                            )
                            navigation.page == RootPage.DEVICES -> DeviceHubScreen(
                                vm = deviceVm,
                                onAdd = chooseDevice,
                                onConnect = { device ->
                                    if (hasLocalNetworkPermission(container.appContext)) {
                                        navigation = navigation.prepareConnection(RootPage.REMOTE)
                                        deviceVm.connect(device)
                                    } else navigation = navigation.requestConnection(RootPage.REMOTE)
                                },
                                onFiles = { navigation = navigation.open(RootPage.FILES) },
                                onInfo = { navigation = navigation.open(RootPage.INFO) },
                                onDiagnostics = { navigation = navigation.open(RootPage.DIAGNOSTICS) },
                                onSettings = { navigation = navigation.open(RootPage.SETTINGS) },
                                onChooseDevice = chooseDevice,
                            )
                            navigation.page == RootPage.SETTINGS -> SettingsScreen(
                                container,
                                onBack = back,
                            )
                            else -> CompositionLocalProvider(
                                LocalViewModelStoreOwner provides tvOwner,
                                LocalTvViewModelScope provides (binding?.key ?: "disconnected"),
                            ) {
                                when (navigation.page) {
                                    RootPage.REMOTE -> key(binding?.key) {
                                        RemoteScreen(container, onOpenSettings = { navigation = navigation.open(RootPage.SETTINGS) }, onOpenIr = { showIr = true }, onImmersiveChange = { immersive = it }, onChooseDevice = chooseDevice)
                                    }
                                    RootPage.APPS -> key(binding?.key) { AppsScreen(container, onChooseDevice = chooseDevice) }
                                    RootPage.FILES -> FilesScreen(
                                        container, onBack = back,
                                        sharedUpload = inbox.upload,
                                        onSharedUploadStart = container.shares::beginUpload,
                                        onSharedUploadFinish = container.shares::finishUpload,
                                        onSharedChooseTarget = { navigation = navigation.open(RootPage.SHARE) },
                                    )
                                    RootPage.INFO -> TvInfoScreen(container, back, { navigation = navigation.open(RootPage.FILES) })
                                    RootPage.DIAGNOSTICS -> DiagnosticsScreen(container, onBack = back)
                                    else -> Unit
                                }
                            }
                        }
                        if (!showingConnection && binding != null && controlLink.bindingKey == binding.key) {
                            ConnectionNotice(controlLink, onRetry = container.connectionHealth::retry,
                                modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(10.dp))
                        }
                    }
                    if (inbox.current != null && navigation.page != RootPage.SHARE &&
                        !(navigation.page == RootPage.FILES && inbox.upload != null)) {
                        SharePendingBar(inbox.items.size) { navigation = navigation.open(RootPage.SHARE) }
                    }
                    if (!(navigation.page == RootPage.REMOTE && connected && immersive)) {
                        val mainTabs = listOf(RootPage.REMOTE, RootPage.APPS, RootPage.DEVICES)
                        TelaTabBar(listOf(
                            Triple(TelaIcons.Remote, stringResource(R.string.tab_remote), navigation.mainTab == RootPage.REMOTE),
                            Triple(TelaIcons.Apps, stringResource(R.string.tab_apps), navigation.mainTab == RootPage.APPS),
                            Triple(TelaIcons.Settings, stringResource(R.string.tab_devices), navigation.mainTab == RootPage.DEVICES),
                        ), onSelect = {
                            deviceVm.setAutoConnectAllowed(false)
                            navigation = navigation.selectTab(mainTabs[it])
                        })
                    }
                }
            }
        }
        DeviceDialogs(deviceVm, showError = !showingConnection || showIr)
    }
    autoUpdateResult?.let { result ->
        AlertDialog(
            onDismissRequest = { autoUpdateResult = null },
            title = { Text(stringResource(R.string.update_available_title)) },
            text = {
                Text(
                    buildString {
                        append(stringResource(R.string.update_available_message, versionName, result.version))
                        if (result.notes.isNotBlank()) append("\n\n").append(result.notes)
                    },
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    openUrl(context, result.url)
                    autoUpdateResult = null
                }) { Text(stringResource(R.string.update_open)) }
            },
            dismissButton = {
                TextButton(onClick = { autoUpdateResult = null }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}

private fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}
