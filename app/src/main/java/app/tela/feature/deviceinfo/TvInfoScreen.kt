package app.tela.feature.deviceinfo

import app.tela.core.data.MemoryCapacity
import app.tela.core.data.StorageCapacity
import app.tela.core.data.OutputDisplay
import app.tela.core.data.TvInfoParsers

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tela.AppContainer
import app.tela.R
import app.tela.core.data.*
import app.tela.core.model.ConnState
import app.tela.ui.PageHeader
import app.tela.ui.HeaderAction
import app.tela.ui.TelaIcons
import app.tela.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun TvInfoScreen(container: AppContainer, onBack: () -> Unit, onOpenFiles: () -> Unit) {
    val connection by container.session.state.collectAsStateWithLifecycle()
    val binding = runCatching { container.session.binding() }.getOrNull()
    val identity = binding?.let { it.generation to it.device.id }
    var information by remember(identity) { mutableStateOf<TvInformation?>(null) }
    var failureDetail by remember(identity) { mutableStateOf<String?>(null) }
    var showFailureDetail by remember { mutableStateOf(false) }
    var loading by remember(identity) { mutableStateOf(false) }
    var failure by remember(identity) { mutableStateOf<Int?>(null) }
    var refresh by remember(identity) { mutableIntStateOf(0) }
    LaunchedEffect(identity, refresh) {
        if (connection !is ConnState.Connected || identity == null) {
            failure = R.string.tv_info_connect_first
            return@LaunchedEffect
        }
        loading = true
        failure = null
        try {
            information = container.info.refresh()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: TvInfoChangedException) {
            information = null
            failure = R.string.tv_info_changed
        } catch (error: Exception) {
            failureDetail = generateSequence<Throwable>(error) { it.cause }.take(6).joinToString("\n") {
                it.javaClass.simpleName + ": " + (it.message ?: "No detail")
            }
            android.util.Log.e("TelaInfo", "TV information read failed", error)
            failure = R.string.tv_info_failed
        } finally {
            loading = false
        }
    }
    val current = information?.takeIf { container.info.isCurrent(it.generation, it.deviceId) }
    InfoPage(R.string.tv_info_title, onBack, loading, { refresh++ }, deviceName = (connection as? ConnState.Connected)?.device?.displayName) {
        failure?.let { Failure(it, loading) { refresh++ } }
        if (failure != null && failureDetail != null) TextButton(onClick = { showFailureDetail = true }) {
            Text(stringResource(R.string.preview_details))
        }
        current?.let { info ->
            if (info.failedQueries > 0) Note(R.string.tv_info_partial)
            Section(R.string.tv_info_identity) {
                Field(R.string.tv_info_device, info.deviceName)
                Field(R.string.tv_info_manufacturer, info.manufacturer)
                Field(R.string.tv_info_brand, info.brand)
                Field(R.string.tv_info_model, info.model)
                Field(R.string.tv_info_android, info.androidVersion)
                Field(R.string.tv_info_api, info.apiLevel?.toString())
                Field(R.string.tv_info_build, info.buildId)
                Field(R.string.tv_info_patch, info.securityPatch)
            }
            Section(R.string.tv_info_hardware) {
                Field(R.string.tv_info_arch, info.architecture)
                Field(R.string.tv_info_cores, info.cpuCores?.toString())
                Field(R.string.tv_info_soc, info.soc)
            }
            Section(R.string.tv_info_capacity) {
                Capacity(R.string.tv_info_memory, info.memory.totalBytes, info.memory.availableBytes)
                Capacity(R.string.tv_info_storage, info.storage?.totalBytes, info.storage?.availableBytes)
                TextButton(onClick = onOpenFiles) { Text(stringResource(R.string.tv_info_open_files)) }
            }
            Section(R.string.tv_info_display) {
                val display = info.output
                Field(R.string.tv_info_resolution, if (display.width != null && display.height != null) stringResource(R.string.tv_info_resolution_value, display.width, display.height) else null)
                Field(R.string.tv_info_refresh_rate, display.refreshHz?.let { stringResource(R.string.tv_info_hz_value, it) })
                Note(R.string.tv_info_display_note)
            }
            Section(R.string.tv_info_network) {
                Field(R.string.tv_info_ip, info.addresses.takeIf { it.isNotEmpty() }?.joinToString("\n"))
                Field(R.string.tv_info_transport, transportLabel(info.transport))
            }
            val context = LocalContext.current
            val resources = LocalResources.current
            TextButton(
                onClick = {
                    if (container.info.isCurrent(info.generation, info.deviceId)) {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        if (clipboard != null) {
                            clipboard.setPrimaryClip(ClipData.newPlainText(resources.getString(R.string.tv_info_clip_label), deviceSummary(context, info)))
                            Toast.makeText(context, R.string.tv_info_copied, Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.tv_info_copy)) }
            Note(R.string.tv_info_copy_note)
        }
    }
    if (showFailureDetail) androidx.compose.material3.AlertDialog(
        onDismissRequest = { showFailureDetail = false },
        title = { Text(stringResource(R.string.preview_details)) },
        text = { Text(failureDetail.orEmpty(), modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { showFailureDetail = false }) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
internal fun DiagnosticsScreen(container: AppContainer, onBack: () -> Unit) {
    val connection by container.session.state.collectAsStateWithLifecycle()
    val helpers by container.helpers.preparation.collectAsStateWithLifecycle()
    val binding = runCatching { container.session.binding() }.getOrNull()
    val identity = binding?.let { it.generation to it.device.id }
    var report by remember(identity) { mutableStateOf<TvConnectionDiagnostics?>(null) }
    var loading by remember(identity) { mutableStateOf(false) }
    var failure by remember(identity) { mutableStateOf<Int?>(null) }
    var refresh by remember(identity) { mutableIntStateOf(0) }
    LaunchedEffect(identity, connection::class, refresh) {
        loading = true
        failure = null
        try {
            report = container.info.diagnose()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: TvInfoChangedException) {
            report = null
            failure = R.string.tv_info_changed
        } catch (_: Exception) {
            report = null
            failure = R.string.tv_info_failed
        } finally { loading = false }
    }
    val current = report?.takeIf {
        if (it.generation != null && it.deviceId != null) container.info.isCurrent(it.generation, it.deviceId)
        else connection !is ConnState.Connected
    }
    InfoPage(R.string.tv_diag_title, onBack, loading, { refresh++ }, deviceName = (connection as? ConnState.Connected)?.device?.displayName) {
        Note(R.string.tv_diag_local_note)
        failure?.let { Failure(it, loading) { refresh++ } }
        current?.let { diagnostic ->
            Section(R.string.tv_diag_permission) {
                Text(
                    stringResource(when {
                        !diagnostic.permissionRequired -> R.string.tv_diag_permission_not_required
                        diagnostic.permissionGranted -> R.string.tv_diag_permission_granted
                        else -> R.string.tv_diag_permission_denied
                    }),
                    color = if (diagnostic.permissionGranted) Mint else Danger,
                    fontSize = 13.sp,
                )
                if (!diagnostic.permissionGranted) Note(R.string.tv_diag_permission_advice)
            }
            Section(R.string.tv_diag_target) {
                Text(diagnostic.host?.let { "$it:${diagnostic.port}" } ?: stringResource(R.string.tv_info_unknown), color = TextPrimary, fontSize = 13.sp)
                Note(R.string.tv_diag_numeric_note)
            }
            Section(R.string.tv_diag_session) {
                Text(stringResource(if (diagnostic.connected) R.string.tv_diag_connected else R.string.tv_diag_disconnected), color = if (diagnostic.connected) Mint else Danger)
                if (!diagnostic.connected) Note(R.string.tv_info_connect_first)
            }
            Section(R.string.tv_diag_tcp) {
                CheckResult(diagnostic.tcpReachable)
                if (diagnostic.tcpReachable == false) Note(R.string.tv_diag_tcp_advice)
            }
            Section(R.string.tv_diag_echo) {
                CheckResult(diagnostic.adbEchoPassed)
                Field(R.string.tv_diag_latency, diagnostic.echoRoundTripMs?.let { stringResource(R.string.tv_diag_ms, it) })
                Note(R.string.tv_diag_echo_note)
                if (diagnostic.adbEchoPassed == false) Note(R.string.tv_diag_echo_advice)
            }
            Section(R.string.tv_diag_helpers) {
                val phase = if (diagnostic.connected) helpers.phase else HelperPhase.IDLE
                val warning = !helpers.error.isNullOrBlank()
                Text(stringResource(when (phase) {
                    HelperPhase.IDLE -> R.string.tv_diag_helper_idle
                    HelperPhase.PREPARING -> R.string.tv_diag_helper_preparing
                    HelperPhase.READING_APPS -> R.string.tv_diag_helper_reading
                    HelperPhase.READY -> if (warning) R.string.tv_diag_helper_warning else R.string.tv_diag_helper_ready
                    HelperPhase.FAILED -> R.string.tv_diag_helper_failed
                }), color = if (phase == HelperPhase.FAILED || (phase == HelperPhase.READY && warning)) Danger else TextPrimary, fontSize = 13.sp)
                Note(R.string.tv_diag_helper_note)
                if (phase == HelperPhase.FAILED || warning) Note(R.string.tv_diag_helper_advice)
            }
        }
    }
}

@Composable
private fun InfoPage(
    title: Int,
    onBack: () -> Unit,
    loading: Boolean,
    onRefresh: () -> Unit,
    deviceName: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Ink)) {
        PageHeader(title = stringResource(title), deviceName = deviceName, onBack = onBack) {
            HeaderAction(
                icon = TelaIcons.Refresh,
                description = stringResource(R.string.tv_info_refresh),
                onClick = onRefresh,
                enabled = !loading,
            )
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (loading) Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.tv_info_loading), color = TextMuted, fontSize = 12.sp)
            }
            content()
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun Section(title: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(18.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(title), color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun Field(label: Int, value: String?) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(stringResource(label), color = TextMuted, fontSize = 11.sp)
        Text(value ?: stringResource(R.string.tv_info_unknown), color = TextPrimary, fontSize = 13.sp)
    }
}

@Composable
private fun Capacity(label: Int, total: Long?, available: Long?) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(stringResource(label), color = TextPrimary, fontSize = 13.sp)
        Field(R.string.tv_info_total, total?.let { Formatter.formatFileSize(context, it) })
        Field(R.string.tv_info_available, available?.let { Formatter.formatFileSize(context, it) })
        if (total != null && total > 0 && available != null && available in 0..total) {
            LinearProgressIndicator(progress = { (1.0 - available.toDouble() / total).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = Accent)
        }
    }
}

@Composable
private fun Note(text: Int) { Text(stringResource(text), color = TextMuted, fontSize = 11.sp, lineHeight = 17.sp) }

@Composable
private fun Failure(message: Int, loading: Boolean, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Text(stringResource(message), color = Danger, fontSize = 13.sp)
        TextButton(onClick = onRetry, enabled = !loading) { Text(stringResource(R.string.tv_info_retry)) }
    }
}

@Composable
private fun CheckResult(passed: Boolean?) {
    Text(stringResource(when (passed) { true -> R.string.tv_diag_pass; false -> R.string.tv_diag_fail; null -> R.string.tv_diag_skipped }), color = when (passed) { true -> Mint; false -> Danger; null -> TextMuted }, fontSize = 13.sp)
}

@Composable
private fun transportLabel(value: String?): String? = when (value) {
    "wifi" -> stringResource(R.string.tv_info_wifi)
    "ethernet" -> stringResource(R.string.tv_info_ethernet)
    else -> null
}

private fun deviceSummary(context: Context, info: TvInformation): String {
    val values = listOf(
        R.string.tv_info_manufacturer to info.manufacturer,
        R.string.tv_info_brand to info.brand,
        R.string.tv_info_model to info.model,
        R.string.tv_info_android to info.androidVersion,
        R.string.tv_info_api to info.apiLevel?.toString(),
        R.string.tv_info_arch to info.architecture,
        R.string.tv_info_cores to info.cpuCores?.toString(),
        R.string.tv_info_soc to info.soc,
        R.string.tv_info_memory to info.memory.totalBytes?.let { Formatter.formatFileSize(context, it) },
        R.string.tv_info_storage to info.storage?.totalBytes?.let { Formatter.formatFileSize(context, it) },
    )
    return values.joinToString("\n") { (label, value) -> context.getString(label) + ": " + (value ?: context.getString(R.string.tv_info_unknown)) }
}
