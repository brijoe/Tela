package app.tela.ui

import android.Manifest
import android.os.Build
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.ViewModelStore
import app.tela.AppContainer
import app.tela.MainActivity
import app.tela.R
import app.tela.core.data.RemoteKey
import app.tela.core.model.AppSettings
import app.tela.core.model.ConnState
import app.tela.core.model.TvDevice
import app.tela.core.model.TvEndpoint
import app.tela.feature.apps.AppsScreen
import app.tela.feature.connect.ConnectScreen
import app.tela.feature.devices.*
import app.tela.feature.deviceinfo.DiagnosticsScreen
import app.tela.feature.deviceinfo.TvInfoScreen
import app.tela.feature.files.FilesScreen
import app.tela.feature.remote.RemoteScreen
import app.tela.feature.settings.SettingsScreen
import kotlinx.coroutines.launch

@Composable
fun TelaRoot(container: AppContainer) {
    val state by container.session.state.collectAsStateWithLifecycle()
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val controlLink by container.connectionHealth.status.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showIr by rememberSaveable { mutableStateOf(false) }
    var add by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var immersive by remember { mutableStateOf(false) }
    val connected = state is ConnState.Connected
    val context = LocalContext.current
    val activity = context as? MainActivity
    val deviceVm = telaViewModel { DevicesViewModel(container) }
    val deviceUi by deviceVm.ui.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val binding = remember(state) { runCatching { container.session.binding() }.getOrNull() }
    val retainedStores = telaViewModel { TvSessionStores() }
    val tvOwner = retainedStores.ownerFor(binding?.key)
    var hasLan by remember { mutableStateOf(Build.VERSION.SDK_INT < 37 || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasLan = it }
    val ready: () -> Unit = { picker = false; add = false; tab = 0 }

    DisposableEffect(binding?.key, settings.volumeKeys, showIr, add, picker) {
        activity?.volumeHandler = { up ->
            val target = binding
            if (target != null && settings.volumeKeys && !showIr && !add && !picker && container.session.matches(target)) {
                scope.launch { runCatching { container.repository.key(if (up) RemoteKey.VOLUME_UP else RemoteKey.VOLUME_DOWN, target) } }
                true
            } else false
        }
        onDispose { activity?.volumeHandler = null }
    }
    BackHandler(enabled = tab != 0 && !showIr) { tab = if (tab > 2) 2 else 0 }
    CompositionLocalProvider(LocalHapticsEnabled provides settings.haptics) {
        if (showIr) {
            BackHandler { showIr = false }
            app.tela.feature.ir.IrRemoteScreen(onBack = { showIr = false })
        } else {
            TelaBackground {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    Box(Modifier.weight(1f)) {
                        CompositionLocalProvider(LocalViewModelStoreOwner provides tvOwner, LocalTvViewModelScope provides (binding?.key ?: "disconnected")) {
                        when (tab) {
                            0 -> if (connected) {
                                key(binding?.key) {
                                    RemoteScreen(container, onOpenSettings = { tab = 7 }, onImmersiveChange = { immersive = it }, onChooseDevice = { picker = true })
                                }
                            } else ConnectScreen(container, onOpenIr = { showIr = true })
                            1 -> if (connected) {
                                key(binding?.key) { AppsScreen(container, onChooseDevice = { picker = true }) }
                            } else DeviceHubScreen(deviceVm, { add = true }, ready, { tab = 4 }, { tab = 5 }, { tab = 6 }, { tab = 7 }, onChooseDevice = { picker = true })
                            4 -> FilesScreen(container) { tab = 2 }
                            5 -> TvInfoScreen(container, { tab = 2 }, { tab = 4 })
                            6 -> DiagnosticsScreen(container) { tab = 2 }
                            7 -> SettingsScreen(container, onOpenIr = { showIr = true }, onManageDevices = { tab = 2 }, onBack = { tab = 2 })
                            else -> DeviceHubScreen(deviceVm, { add = true }, ready, { tab = 4 }, { tab = 5 }, { tab = 6 }, { tab = 7 }, onChooseDevice = { picker = true })
                        }
                        }
                        if (binding != null && controlLink.bindingKey == binding.key) {
                            ConnectionNotice(
                                controlLink, onRetry = container.connectionHealth::retry,
                                modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(10.dp),
                            )
                        }
                    }
                    if (!(tab == 0 && connected && immersive)) {
                        TelaTabBar(listOf(
                            Triple(TelaIcons.Remote, stringResource(R.string.tab_remote), tab == 0),
                            Triple(TelaIcons.Apps, stringResource(R.string.tab_apps), tab == 1),
                            Triple(TelaIcons.Settings, stringResource(R.string.tab_devices), tab >= 2),
                        ), onSelect = { tab = it })
                    }
                }
            }
        }
        if (picker) DevicePicker(deviceVm, { picker = false }, { picker = false; add = true }, ready)
        DeviceDialogs(deviceVm, ready)
        if (add) {
            var endpoint by remember { mutableStateOf("") }
            val valid = TvEndpoint.parse(endpoint)
            AlertDialog(
                onDismissRequest = { if (!deviceUi.connecting) add = false },
                title = { Text(stringResource(R.string.devices_add)) },
                text = {
                    Column {
                        OutlinedTextField(endpoint, onValueChange = { endpoint = it }, label = { Text(stringResource(R.string.devices_endpoint)) }, singleLine = true)
                        Text(stringResource(R.string.connect_tip_body), style = MaterialTheme.typography.bodySmall)
                        if (!hasLan) TextButton(onClick = { if (Build.VERSION.SDK_INT >= 37) permissions.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) }) {
                            Text(stringResource(R.string.connect_perm_grant))
                        }
                        if (deviceUi.connecting) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                },
                confirmButton = { TextButton(enabled = valid != null && hasLan && !deviceUi.connecting, onClick = {
                    valid?.let { deviceVm.connect(TvDevice("${it.host}:${it.port}", it.host, it.host, it.port), ready) }
                }) { Text(stringResource(R.string.action_connect)) } },
                dismissButton = { TextButton(onClick = { add = false }, enabled = !deviceUi.connecting) { Text(stringResource(R.string.action_cancel)) } },
            )
        }
    }
}
