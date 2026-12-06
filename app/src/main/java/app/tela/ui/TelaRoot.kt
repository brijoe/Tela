package app.tela.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import app.tela.AppContainer
import app.tela.MainActivity
import app.tela.R
import app.tela.core.adb.hasLocalNetworkPermission
import app.tela.core.data.RemoteKey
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
import kotlinx.coroutines.launch

private val navigationSaver = listSaver<RootNavigationState, String>(
    save = { it.savedPages() },
    restore = { RootNavigationState.restore(it) },
)

@Composable
fun TelaRoot(container: AppContainer) {
    val state by container.session.state.collectAsStateWithLifecycle()
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val controlLink by container.connectionHealth.status.collectAsStateWithLifecycle()
    var navigation by rememberSaveable(stateSaver = navigationSaver) { mutableStateOf(RootNavigationState()) }
    var showIr by rememberSaveable { mutableStateOf(false) }
    var immersive by remember { mutableStateOf(false) }
    val connected = state is ConnState.Connected
    val activity = LocalActivity.current as? MainActivity
    // Device selection and connection work outlive a TV session and Activity recreation.
    val deviceVm = telaViewModel { DevicesViewModel(container) }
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

    // Consume completion with the current navigation, never a callback retained by an old Activity.
    LaunchedEffect(deviceUi.connectionRevision) {
        if (handledConnection != deviceUi.connectionRevision) {
            if (deviceUi.connectionRevision > 0) navigation = navigation.connectionReady()
            handledConnection = deviceUi.connectionRevision
        }
    }
    DisposableEffect(binding?.key, settings.volumeKeys, showIr, showingConnection) {
        activity?.volumeHandler = { up ->
            val target = binding
            if (target != null && settings.volumeKeys && !showIr && !showingConnection && container.session.matches(target)) {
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
                                onOpenIr = { showIr = true },
                                onManageDevices = { navigation = navigation.selectTab(RootPage.DEVICES) },
                                onBack = back,
                            )
                            else -> CompositionLocalProvider(
                                LocalViewModelStoreOwner provides tvOwner,
                                LocalTvViewModelScope provides (binding?.key ?: "disconnected"),
                            ) {
                                when (navigation.page) {
                                    RootPage.REMOTE -> key(binding?.key) {
                                        RemoteScreen(container, onOpenSettings = { navigation = navigation.open(RootPage.SETTINGS) }, onImmersiveChange = { immersive = it }, onChooseDevice = chooseDevice)
                                    }
                                    RootPage.APPS -> key(binding?.key) { AppsScreen(container, onChooseDevice = chooseDevice) }
                                    RootPage.FILES -> FilesScreen(container, onBack = back)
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
}
