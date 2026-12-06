package app.tela.feature.share

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tela.AppContainer
import app.tela.R
import app.tela.core.model.ConnState
import app.tela.feature.apps.ApkInstallUi
import app.tela.ui.PageHeader
import app.tela.ui.TelaButton
import app.tela.ui.TelaCard
import app.tela.ui.TelaIcons
import app.tela.ui.theme.Danger
import app.tela.ui.theme.TextMuted
import app.tela.ui.theme.TextPrimary

@Composable
internal fun ShareImportScreen(
    container: AppContainer,
    vm: ShareImportViewModel,
    onChooseDevice: () -> Unit,
    onChooseDirectory: () -> Unit,
    onBack: () -> Unit,
) {
    val inbox by container.shares.state.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val install by vm.apkInstall.collectAsStateWithLifecycle()
    val connection by container.session.state.collectAsStateWithLifecycle()
    val target = (connection as? ConnState.Connected)?.device
    val busy = install.busy || inbox.upload?.inProgress == true
    val leave: () -> Unit = {
        if (!busy) {
            if (inbox.current == null) container.shares.clearError()
            onBack()
        }
    }
    BackHandler(onBack = leave)
    LaunchedEffect(inbox.current?.id, inbox.error) {
        if (inbox.current == null && inbox.error == null) onBack()
    }
    Column(Modifier.fillMaxSize()) {
        PageHeader(title = stringResource(R.string.share_import_title), onBack = leave)
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            inbox.error?.let { error ->
                Text(stringResource(when (error) {
                    ShareInputError.NO_FILE -> R.string.share_no_file
                    ShareInputError.MULTIPLE_FILES -> R.string.share_multiple
                    ShareInputError.UNSUPPORTED_URI -> R.string.share_uri_unsupported
                    ShareInputError.QUEUE_FULL -> R.string.share_queue_full
                    ShareInputError.EXPIRED -> R.string.share_expired
                }), color = Danger, fontSize = 14.sp)
            }
            if (inbox.current != null) {
                TelaCard(Modifier.fillMaxWidth()) {
                    when {
                        ui.loading || ui.id != inbox.current?.id -> CircularProgressIndicator(Modifier.size(24.dp))
                        ui.name.isNotBlank() -> {
                            Text(ui.name, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text(ui.size?.let { Formatter.formatFileSize(LocalContext.current, it) }
                                ?: stringResource(R.string.share_size_unknown), color = TextMuted, fontSize = 12.sp,
                                modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                    ui.error?.let { Text(it, color = Danger, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
                }
                Text(stringResource(R.string.share_review_notice), color = TextMuted, fontSize = 13.sp)
                TelaCard(Modifier.fillMaxWidth()) {
                    Text(if (target != null) stringResource(R.string.share_target, target.displayName)
                        else stringResource(R.string.share_connect_first), color = TextPrimary, fontSize = 14.sp)
                    TextButton(onClick = onChooseDevice, enabled = !busy) { Text(stringResource(R.string.share_choose_tv)) }
                }
                if (inbox.upload?.inProgress == true) {
                    Text(stringResource(R.string.share_upload_in_progress), color = TextMuted, fontSize = 14.sp)
                    TelaButton(stringResource(R.string.share_view_upload), onChooseDirectory, icon = TelaIcons.ChevronRight)
                } else {
                    if (ui.apk) TelaButton(
                        text = stringResource(R.string.share_install), onClick = vm::install,
                        enabled = target != null && !ui.loading && ui.name.isNotBlank() && !busy,
                        icon = TelaIcons.Play,
                    )
                    TelaButton(
                        text = stringResource(R.string.share_choose_directory),
                        onClick = { if (vm.stageUpload()) onChooseDirectory() },
                        enabled = target != null && !ui.loading && ui.name.isNotBlank() && !busy,
                        primary = !ui.apk, icon = TelaIcons.Plus,
                    )
                }
                TextButton(onClick = { vm.discard() }, enabled = !busy) { Text(stringResource(R.string.share_discard)) }
                if (inbox.items.size > 1) Text(stringResource(R.string.share_waiting, inbox.items.size - 1), color = TextMuted, fontSize = 12.sp)
            } else {
                TelaButton(stringResource(R.string.action_back), leave)
            }
        }
    }
    ApkInstallUi(install, vm::confirmInstall, vm::cancelInstall, vm::dismissInstall)
}

@Composable
internal fun SharePendingBar(count: Int, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(app.tela.ui.theme.Surface).padding(horizontal = 18.dp, vertical = 4.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.share_pending, count), color = TextPrimary, fontSize = 13.sp,
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = onOpen) { Text(stringResource(R.string.share_pending_open)) }
    }
}
