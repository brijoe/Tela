package app.tela.feature.apps

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tela.R
import app.tela.core.data.ApkInstallPhase
import app.tela.core.data.ApkInstallState
import app.tela.ui.theme.Danger
import app.tela.ui.theme.Surface
import app.tela.ui.theme.TextMuted

@Composable
internal fun ApkInstallUi(
    state: ApkInstallState,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (state.phase == ApkInstallPhase.IDLE) return
    val context = LocalContext.current
    val summary = state.summary
    val awaiting = state.phase == ApkInstallPhase.AWAITING_CONFIRMATION
    val title = when (state.phase) {
        ApkInstallPhase.AWAITING_CONFIRMATION -> R.string.apk_confirm_title
        ApkInstallPhase.PREPARING -> R.string.apk_preparing
        ApkInstallPhase.CONNECTING -> R.string.apk_connecting
        ApkInstallPhase.UPLOADING -> R.string.apk_uploading
        ApkInstallPhase.INSTALLING -> R.string.apk_installing
        ApkInstallPhase.SUCCEEDED -> R.string.apk_success
        ApkInstallPhase.CANCELLED -> R.string.apk_cancelled
        ApkInstallPhase.RESULT_UNKNOWN -> R.string.apk_result_unknown
        else -> R.string.apk_failed
    }
    AlertDialog(
        onDismissRequest = { if (state.busy) onCancel() else onDismiss() },
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (summary != null) {
                    if (awaiting) {
                        ApkInfoRow(stringResource(R.string.apk_label_name), summary.applicationName)
                        ApkInfoRow(stringResource(R.string.apk_label_package), summary.packageName)
                        ApkInfoRow(stringResource(R.string.apk_label_version), "${summary.versionName ?: "—"} (${summary.versionCode})")
                        ApkInfoRow(stringResource(R.string.apk_label_size), Formatter.formatFileSize(context, summary.sizeBytes))
                        ApkInfoRow(stringResource(R.string.apk_label_target), summary.targetName)
                        Text(stringResource(R.string.apk_confirm_body), color = TextMuted, fontSize = 12.sp)
                    } else {
                        Text(summary.applicationName, fontSize = 14.sp)
                        Text(stringResource(R.string.apk_target_value, summary.targetName), color = TextMuted, fontSize = 11.sp)
                    }
                }
                when (state.phase) {
                    ApkInstallPhase.PREPARING, ApkInstallPhase.CONNECTING -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (state.bytes > 0) Text(Formatter.formatFileSize(context, state.bytes), fontSize = 11.sp, color = TextMuted)
                        Text(stringResource(if (state.phase == ApkInstallPhase.PREPARING) R.string.apk_prepare_notice else R.string.apk_connect_notice), color = TextMuted, fontSize = 11.sp)
                    }
                    ApkInstallPhase.UPLOADING -> {
                        val total = state.total
                        if (total != null && total > 0) {
                            LinearProgressIndicator(progress = { (state.bytes.toDouble() / total).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            Text(stringResource(R.string.apk_bytes, Formatter.formatFileSize(context, state.bytes), Formatter.formatFileSize(context, total)), fontSize = 11.sp, color = TextMuted)
                        } else LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(R.string.apk_upload_timeout), fontSize = 11.sp, color = TextMuted)
                    }
                    ApkInstallPhase.INSTALLING -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(R.string.apk_install_notice), color = TextMuted, fontSize = 11.sp)
                    }
                    ApkInstallPhase.RESULT_UNKNOWN -> Text(stringResource(R.string.apk_unknown_body), color = Danger, fontSize = 12.sp)
                    ApkInstallPhase.CANCELLED -> Text(stringResource(R.string.apk_cancelled_body), color = TextMuted, fontSize = 12.sp)
                    ApkInstallPhase.SUCCEEDED -> Text(stringResource(R.string.apk_success_body), color = TextMuted, fontSize = 12.sp)
                    else -> Unit
                }
                state.detail?.takeIf { it.isNotBlank() }?.let { Text(it, color = Danger, fontSize = 11.sp) }
            }
        },
        confirmButton = {
            if (awaiting) TextButton(onClick = onConfirm) { Text(stringResource(R.string.apk_confirm_install)) }
            else if (!state.busy) TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
        dismissButton = {
            if (state.busy) TextButton(onClick = onCancel) {
                Text(stringResource(if (state.phase == ApkInstallPhase.INSTALLING) R.string.apk_stop_waiting else R.string.action_cancel))
            }
        },
        containerColor = Surface,
    )
}

@Composable
private fun ApkInfoRow(label: String, value: String) {
    Column {
        Text(label, color = TextMuted, fontSize = 10.sp)
        Text(value, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
    }
}
