package app.tela.feature.devices

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tela.R
import app.tela.core.data.DeviceTaskStatus
import app.tela.core.model.ConnState
import app.tela.core.model.TvDevice
import app.tela.core.model.TvEndpoint
import app.tela.ui.PageHeader
import app.tela.ui.HeaderAction
import app.tela.ui.SectionTitle
import app.tela.ui.StatusDot
import app.tela.ui.TelaCard
import app.tela.ui.TelaIcons
import app.tela.ui.theme.*

@Composable
internal fun DeviceHubScreen(
    vm: DevicesViewModel,
    onAdd: () -> Unit,
    onRemote: () -> Unit,
    onFiles: () -> Unit,
    onInfo: () -> Unit,
    onDiagnostics: () -> Unit,
    onSettings: () -> Unit,
    onChooseDevice: () -> Unit,
) {
    val devices by vm.devices.collectAsStateWithLifecycle()
    val state by vm.connection.collectAsStateWithLifecycle()
    val target by vm.selected.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val connected = (state as? ConnState.Connected)?.device
    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title = stringResource(R.string.tab_devices),
            actions = {
                HeaderAction(
                    icon = TelaIcons.Plus,
                    description = stringResource(R.string.devices_add),
                    onClick = onAdd,
                    enabled = !ui.connecting,
                    emphasized = true,
                )
            },
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        ) {
        Spacer(Modifier.height(10.dp))
        if (devices.isEmpty()) {
            TelaCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.devices_empty), color = TextMuted, fontSize = 12.sp)
            }
        }
        devices.forEach { device ->
            val current = connected?.id == device.id
            var menu by remember(device.id) { mutableStateOf(false) }
            TelaCard(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).background(Color(0xFF24314B), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                        Icon(TelaIcons.Tv, null, Modifier.size(22.dp), tint = Accent)
                    }
                    Column(Modifier.weight(1f).padding(start = 11.dp)) {
                        Text(device.displayName, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        deviceModelSubtitle(device)?.let { model ->
                            Text(model, color = TextMuted, fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(TelaIcons.More, stringResource(R.string.devices_more), Modifier.size(18.dp), tint = TextMuted) }
                        DropdownMenu(menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.devices_rename)) }, onClick = { menu = false; vm.rename(device) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.devices_address)) }, onClick = { menu = false; vm.address(device) })
                            if (current) DropdownMenuItem(text = { Text(stringResource(R.string.devices_disconnect)) }, onClick = { menu = false; vm.disconnect() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.devices_forget), color = Danger) }, onClick = { menu = false; vm.forget(device) })
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (current) StatusDot()
                    Text(
                        when {
                            current -> stringResource(R.string.devices_current)
                            target?.id == device.id && state is ConnState.Connecting -> stringResource(R.string.remote_connecting)
                            target?.id == device.id && state is ConnState.Failed -> stringResource(R.string.connect_failed_unknown)
                            else -> stringResource(R.string.devices_saved)
                        },
                        fontSize = 11.sp, color = if (current) Mint else TextMuted,
                        modifier = Modifier.weight(1f),
                    )
                    if (current) {
                        TextButton(onClick = onChooseDevice) {
                            Text(stringResource(R.string.devices_switch))
                            Icon(TelaIcons.ChevronRight, null, Modifier.size(14.dp))
                        }
                    } else {
                        TextButton(onClick = { vm.connect(device, onRemote) }, enabled = !ui.connecting) {
                            Text(stringResource(R.string.devices_connect_use), fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        if (ui.connecting) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 5.dp))
        Spacer(Modifier.height(10.dp))
        TelaCard(Modifier.fillMaxWidth(), padding = 0) {
            ManagementRow(stringResource(R.string.devices_files), stringResource(R.string.devices_files_hint), connected != null, onFiles)
            ManagementRow(stringResource(R.string.devices_info), stringResource(R.string.devices_info_hint), connected != null, onInfo)
            ManagementRow(stringResource(R.string.devices_diagnostics), stringResource(R.string.devices_diagnostics_hint), true, onDiagnostics)
            ManagementRow(stringResource(R.string.settings_title), stringResource(R.string.devices_settings_hint), true, onSettings)
        }
        if (connected == null) Text(stringResource(R.string.devices_connect_required), fontSize = 11.sp, color = TextMuted, modifier = Modifier.padding(top = 8.dp))
        val active = tasks.filter { it.status == DeviceTaskStatus.RUNNING }
        if (active.isNotEmpty()) {
            SectionTitle(stringResource(R.string.devices_tasks))
            active.forEach { task ->
                TelaCard(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Text(task.binding.device.displayName, color = Accent, fontSize = 11.sp)
                    Text(task.label, color = TextPrimary, fontSize = 12.sp, maxLines = 2)
                    if (task.total != null && task.total > 0) LinearProgressIndicator(
                        progress = { (task.bytes.toDouble() / task.total).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
                    ) else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 7.dp))
                    TextButton(onClick = { vm.cancelTask(task.id) }) { Text(stringResource(R.string.action_cancel)) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ManagementRow(title: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, color = if (enabled) TextPrimary else TextMuted)
            Text(description, fontSize = 10.sp, color = TextMuted, modifier = Modifier.padding(top = 3.dp))
        }
        Icon(TelaIcons.ChevronRight, null, Modifier.size(16.dp), tint = TextMuted)
    }
}

@Composable
internal fun DevicePicker(vm: DevicesViewModel, onDismiss: () -> Unit, onAdd: () -> Unit, onReady: () -> Unit) {
    val devices by vm.devices.collectAsStateWithLifecycle()
    val state by vm.connection.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val current = (state as? ConnState.Connected)?.device
    AlertDialog(
        onDismissRequest = { if (!ui.connecting) onDismiss() },
        title = { Text(stringResource(R.string.devices_choose)) },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                if (devices.isEmpty()) Text(stringResource(R.string.devices_empty), color = TextMuted)
                devices.forEach { device ->
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !ui.connecting) { vm.connect(device, onReady) }.padding(vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(device.displayName, color = TextPrimary, fontSize = 14.sp)
                            Text(if (current?.id == device.id) stringResource(R.string.devices_current) else stringResource(R.string.devices_saved), color = TextMuted, fontSize = 10.sp)
                        }
                        Icon(if (current?.id == device.id) TelaIcons.Check else TelaIcons.ChevronRight, null, Modifier.size(18.dp), tint = Accent)
                    }
                }
                if (ui.connecting) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = onAdd, enabled = !ui.connecting) { Text(stringResource(R.string.devices_add)) } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !ui.connecting) { Text(stringResource(R.string.action_close)) } },
        containerColor = Surface,
    )
}

@Composable
internal fun DeviceDialogs(vm: DevicesViewModel, onReady: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    ui.rename?.let { target ->
        var value by remember(target.id) { mutableStateOf(target.alias ?: target.name) }
        val valid = value.trim().length in 1..40 && value.none { it.isISOControl() }
        AlertDialog(
            onDismissRequest = { vm.rename(null) },
            title = { Text(stringResource(R.string.devices_rename)) },
            text = { OutlinedTextField(value, onValueChange = { value = it }, label = { Text(stringResource(R.string.devices_name)) }, singleLine = true, isError = !valid) },
            confirmButton = { TextButton(onClick = { vm.saveRename(value) }, enabled = valid) { Text(stringResource(R.string.action_done)) } },
            dismissButton = { TextButton(onClick = { vm.rename(null) }) { Text(stringResource(R.string.action_cancel)) } },
            containerColor = Surface,
        )
    }
    ui.address?.let { target ->
        var value by remember(target.id) { mutableStateOf(if (':' in target.host) "[${target.host}]:${target.port}" else "${target.host}:${target.port}") }
        AlertDialog(
            onDismissRequest = { if (!ui.connecting) vm.address(null) },
            title = { Text(stringResource(R.string.devices_address)) },
            text = { OutlinedTextField(value, onValueChange = { value = it }, label = { Text(stringResource(R.string.devices_endpoint)) }, singleLine = true, isError = TvEndpoint.parse(value) == null) },
            confirmButton = { TextButton(onClick = { vm.connectAddress(value, onReady) }, enabled = TvEndpoint.parse(value) != null && !ui.connecting) { Text(stringResource(R.string.action_connect)) } },
            dismissButton = { TextButton(onClick = { vm.address(null) }, enabled = !ui.connecting) { Text(stringResource(R.string.action_cancel)) } },
            containerColor = Surface,
        )
    }
    ui.forget?.let { target ->
        AlertDialog(
            onDismissRequest = { vm.forget(null) },
            title = { Text(stringResource(R.string.device_forget_title, target.displayName)) },
            text = { Text(stringResource(R.string.device_forget_body, target.displayName)) },
            confirmButton = { TextButton(onClick = vm::confirmForget) { Text(stringResource(R.string.devices_forget), color = Danger) } },
            dismissButton = { TextButton(onClick = { vm.forget(null) }) { Text(stringResource(R.string.action_cancel)) } },
            containerColor = Surface,
        )
    }
    ui.pendingSwitch?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!ui.connecting) vm.dismissPending() },
            title = { Text(stringResource(R.string.devices_switch_title, target.displayName)) },
            text = { Text(stringResource(R.string.devices_tasks_block)) },
            confirmButton = { TextButton(onClick = vm::cancelTasksAndSwitch, enabled = !ui.connecting) { Text(stringResource(R.string.devices_cancel_switch), color = Danger) } },
            dismissButton = { TextButton(onClick = vm::dismissPending, enabled = !ui.connecting) { Text(stringResource(R.string.devices_keep_current)) } },
            containerColor = Surface,
        )
    }
    ui.error?.let { message ->
        AlertDialog(
            onDismissRequest = vm::dismissError,
            title = { Text(stringResource(R.string.connect_failed_unknown)) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = vm::dismissError) { Text(stringResource(R.string.action_close)) } },
            containerColor = Surface,
        )
    }
}
