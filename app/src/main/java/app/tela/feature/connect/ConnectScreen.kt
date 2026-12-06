package app.tela.feature.connect

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tela.AppContainer
import app.tela.R
import app.tela.core.adb.hasLocalNetworkPermission
import app.tela.core.model.ConnState
import app.tela.core.model.FailureKind
import app.tela.core.model.TvDevice
import app.tela.ui.PageHeader
import app.tela.ui.HeaderAction
import app.tela.ui.HapticTap
import app.tela.ui.TelaButton
import app.tela.ui.TelaCard
import app.tela.ui.TelaIcons
import app.tela.ui.telaViewModel
import app.tela.ui.theme.Accent
import app.tela.ui.theme.Danger
import app.tela.ui.theme.Line
import app.tela.ui.theme.Mint
import app.tela.ui.theme.Surface
import app.tela.ui.theme.TextMuted
import app.tela.ui.theme.TextPrimary
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ConnectUi(
    val scanning: Boolean = false,
    val saved: List<TvDevice> = emptyList(),
    val nearby: List<String> = emptyList(),
    val error: FailureKind? = null,
    val errorDetail: String? = null,
)

/** Discovery belongs to the activity, not to a TV session that a successful connection replaces. */
class ConnectViewModel(private val container: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(ConnectUi())
    private var started = false
    val ui = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            container.devices.devices.collect { list -> _ui.update { it.copy(saved = list) } }
        }
    }

    fun startWhenAllowed() {
        if (started || !hasLocalNetworkPermission(container.appContext)) return
        started = true
        scan()
    }

    fun scan() {
        if (_ui.value.scanning || container.session.state.value is ConnState.Connecting || !hasLocalNetworkPermission(container.appContext)) return
        _ui.update { it.copy(scanning = true, nearby = emptyList(), error = null, errorDetail = null) }
        viewModelScope.launch {
            try {
                container.scanner.scan { host ->
                    _ui.update { state -> if (host in state.nearby) state else state.copy(nearby = state.nearby + host) }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) { _ui.update { it.copy(error = FailureKind.UNKNOWN, errorDetail = failure.message) } }
            finally { _ui.update { it.copy(scanning = false) } }
        }
    }

    fun dismissError() = _ui.update { it.copy(error = null, errorDetail = null) }
}

@Composable
internal fun ConnectScreen(
    container: AppContainer,
    devicesVm: app.tela.feature.devices.DevicesViewModel,
    onConnect: (TvDevice) -> Unit,
    onOpenIr: () -> Unit,
    onBack: (() -> Unit)? = null,
    allowAutoConnect: Boolean = false,
) {
    val vm = telaViewModel { ConnectViewModel(container) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val deviceUi by devicesVm.ui.collectAsStateWithLifecycle()
    val connection by devicesVm.connection.collectAsStateWithLifecycle()
    val currentDevice = (connection as? ConnState.Connected)?.device
    var showManual by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    val connectingTo = deviceUi.connectingTo
    val context = LocalContext.current
    val hasIr = remember { app.tela.feature.ir.IrController(context).hasEmitter }

    var lanGranted by remember { mutableStateOf(hasLocalNetworkPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> lanGranted = granted }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner, context) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) lanGranted = hasLocalNetworkPermission(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(lanGranted) {
        if (lanGranted) vm.startWhenAllowed()
    }
    androidx.compose.runtime.DisposableEffect(lanGranted, allowAutoConnect) {
        devicesVm.setAutoConnectAllowed(lanGranted && allowAutoConnect)
        onDispose { devicesVm.setAutoConnectAllowed(false) }
    }
    val canConnect = lanGranted && !deviceUi.connecting && deviceUi.pendingSwitch == null
    val connect: (TvDevice) -> Unit = { device ->
        if (canConnect) {
            vm.dismissError()
            onConnect(device)
        }
    }

    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title = stringResource(R.string.connect_title),
            subtitle = stringResource(R.string.connect_home_subtitle),
            onBack = onBack,
        ) {
            HeaderAction(
                icon = TelaIcons.Info,
                description = stringResource(R.string.connect_help),
                onClick = { showHelp = true },
            )
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
        ) {
            if (!lanGranted) {
                PermissionCard(
                    onGrant = { permissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) },
                    onSettings = { openAppSettings(context) },
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (ui.scanning && lanGranted && connectingTo == null) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Accent)
                    Text(stringResource(R.string.connect_scanning), color = TextMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                } else {
                    Spacer(Modifier.weight(1f))
                }
                androidx.compose.material3.TextButton(
                    onClick = vm::scan,
                    enabled = lanGranted && !ui.scanning && connectingTo == null,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp),
                ) {
                    Icon(TelaIcons.Refresh, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.connect_search_again), fontSize = 13.sp)
                }
            }

            if (connectingTo != null) {
                TelaCard(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Accent)
                        Column {
                            Text(
                                stringResource(R.string.connect_connecting, connectingTo),
                                color = TextPrimary,
                                fontSize = 14.sp,
                            )
                            Text(
                                stringResource(R.string.connect_pending),
                                color = Color(0xFF8FA6FF),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                }
            }

            deviceUi.error?.let { detail ->
                ErrorBanner(
                    kind = (connection as? ConnState.Failed)?.kind ?: FailureKind.UNKNOWN,
                    detail = detail,
                    onRetry = { if (canConnect) devicesVm.retry() },
                    onDismiss = devicesVm::dismissError,
                )
            }
            ui.error?.let { kind ->
                ErrorBanner(
                    kind = kind,
                    detail = ui.errorDetail,
                    onRetry = vm::scan,
                    onDismiss = vm::dismissError,
                )
            }

            if (ui.saved.isNotEmpty()) {
                Text(
                    stringResource(R.string.connect_saved),
                    color = Color(0xFF7D8AA0),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 16.dp, bottom = 9.dp),
                )
                ui.saved.forEach { device ->
                    DeviceRow(
                        title = device.displayName,
                        subtitle = if (device.port == 5555) device.host else "${device.host}:${device.port}",
                        action = stringResource(if (currentDevice?.id == device.id) R.string.devices_current else R.string.action_connect),
                        highlight = true,
                        enabled = canConnect,
                        onClick = { connect(device) },
                    )
                    Spacer(Modifier.height(9.dp))
                }
            }

            val fresh = ui.nearby.filter { host -> ui.saved.none { it.host == host } }
            if (fresh.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(R.string.connect_nearby),
                        color = Color(0xFF7D8AA0),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                fresh.forEach { host ->
                    DeviceRow(
                        title = host,
                        subtitle = "",
                        action = stringResource(R.string.action_connect),
                        highlight = false,
                        enabled = canConnect,
                        onClick = { connect(TvDevice(id = "$host:5555", name = host, host = host)) },
                    )
                    Spacer(Modifier.height(9.dp))
                }
            }

            if (!ui.scanning && fresh.isEmpty() && ui.saved.isEmpty()) {
                Text(
                    stringResource(R.string.connect_empty),
                    color = Color(0xFF5D6A80),
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }

            Spacer(Modifier.height(14.dp))
            TelaButton(
                text = stringResource(R.string.connect_manual),
                onClick = { showManual = true },
                enabled = canConnect,
                primary = false,
                icon = TelaIcons.Plus,
            )

            if (hasIr) {
                androidx.compose.material3.TextButton(
                    onClick = onOpenIr, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Icon(TelaIcons.Remote, null, tint = Mint, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.connect_use_ir), color = Mint, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showHelp) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text(stringResource(R.string.connect_help)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(stringResource(R.string.connect_tip_body), color = TextPrimary, fontSize = 13.sp, lineHeight = 21.sp)
                    Text(stringResource(R.string.connect_pairing_note), color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp)
                    Text(stringResource(R.string.connect_authorization_help), color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp)
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showHelp = false }) { Text(stringResource(R.string.action_close)) }
            },
            containerColor = Surface,
        )
    }

    if (showManual) {
        ManualIpDialog(
            onDismiss = { showManual = false },
            onConfirm = { host, port ->
                showManual = false
                connect(TvDevice(id = "$host:$port", name = host, host = host, port = port))
            },
        )
    }
}

@Composable
private fun ErrorBanner(
    kind: FailureKind,
    detail: String?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val text = when (kind) {
        FailureKind.TIMEOUT -> stringResource(R.string.connect_failed_timeout)
        FailureKind.REFUSED -> stringResource(R.string.connect_failed_refused)
        FailureKind.AUTH -> stringResource(R.string.connect_failed_auth)
        FailureKind.AUTH_TIMEOUT -> stringResource(R.string.connect_failed_auth_timeout)
        FailureKind.PERMISSION -> stringResource(R.string.connect_perm_title)
        FailureKind.UNKNOWN -> stringResource(R.string.connect_failed_unknown)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x1AFF7A6B))
            .border(1.dp, Color(0x40FF7A6B), RoundedCornerShape(16.dp))
            .padding(13.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(TelaIcons.Info, null, tint = Danger, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(text, color = Color(0xFFFFB4AA), fontSize = 13.sp, lineHeight = 19.sp)
            if (!detail.isNullOrBlank()) {
                Text(
                    detail,
                    color = Color(0xFF8E6B68),
                    fontSize = 12.sp,
                    maxLines = 2,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.action_retry), color = Color(0xFFFFB4AA), fontSize = 14.sp,
                modifier = Modifier.clickable(onClick = onRetry).padding(4.dp),
            )
            Text(
                stringResource(R.string.action_close), color = TextMuted, fontSize = 14.sp,
                modifier = Modifier.clickable(onClick = onDismiss).padding(4.dp),
            )
        }
    }
}

@Composable
fun DeviceRow(
    title: String,
    subtitle: String,
    action: String,
    highlight: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    HapticTap(enabled = enabled, onClick = onClick) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(19.dp))
                .background(Surface)
                .border(1.dp, Line, RoundedCornerShape(19.dp))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (highlight) {
                            Brush.linearGradient(listOf(Color(0xFF2F3F63), Color(0xFF1A2233)))
                        } else {
                            Brush.linearGradient(listOf(Color(0xFF2A3A34), Color(0xFF16211D)))
                        },
                    )
                    .border(1.dp, Color(0x33AABFFF), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(TelaIcons.Tv, null, tint = Color(0xFFB9C9FF), modifier = Modifier.size(21.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                if (subtitle.isNotBlank()) Text(subtitle, color = Color(0xFF75829A), fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp))
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (highlight) Color(0x2E6C8CFF) else Color(0x0FFFFFFF))
                    .border(1.dp, if (highlight) Color(0x736C8CFF) else Color(0x14FFFFFF), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    action,
                    color = if (highlight) Color(0xFFC3D0FF) else Color(0xFFCDD8F0),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun ManualIpDialog(onDismiss: () -> Unit, onConfirm: (String, Int) -> Unit) {
    var value by remember { mutableStateOf("") }
    val endpoint = app.tela.core.model.TvEndpoint.parse(value)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.connect_dialog_title)) },
        text = {
            androidx.compose.material3.OutlinedTextField(
                value = value, onValueChange = { value = it }, singleLine = true,
                placeholder = { Text(stringResource(R.string.connect_dialog_hint)) },
                isError = value.isNotBlank() && endpoint == null,
            )
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                enabled = endpoint != null,
                onClick = { endpoint?.let { onConfirm(it.host, it.port) } },
            ) { Text(stringResource(R.string.action_connect)) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
        containerColor = Surface,
    )
}

@Composable
private fun PermissionCard(onGrant: () -> Unit, onSettings: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0x1AFFB454))
            .border(1.dp, Color(0x40FFB454), RoundedCornerShape(18.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(TelaIcons.Info, null, tint = Color(0xFFFFC46B), modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.connect_perm_title),
                color = Color(0xFFFFD9A0),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            stringResource(R.string.connect_perm_body),
            color = Color(0xFFB9A98F),
            fontSize = 13.sp,
            lineHeight = 19.sp,
            modifier = Modifier.padding(top = 7.dp),
        )
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                stringResource(R.string.connect_perm_grant),
                color = Color(0xFFFFC46B),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onGrant).padding(vertical = 4.dp),
            )
            Text(
                stringResource(R.string.connect_perm_settings),
                color = Color(0xFF9AA6BC),
                fontSize = 14.sp,
                modifier = Modifier.clickable(onClick = onSettings).padding(vertical = 4.dp),
            )
        }
    }
}

private fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
