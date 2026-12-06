package app.tela.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tela.AppContainer
import app.tela.R
import app.tela.core.data.UpdateCheckResult
import app.tela.core.data.UpdateChecker
import app.tela.core.model.AppSettings
import app.tela.core.model.CastQuality
import app.tela.ui.HapticTap
import app.tela.ui.PageHeader
import app.tela.ui.SectionTitle
import app.tela.ui.Segmented
import app.tela.ui.SwitchRow
import app.tela.ui.TelaCard
import app.tela.ui.TelaIcons
import app.tela.ui.applyLanguage
import app.tela.ui.telaViewModel
import app.tela.ui.theme.Danger
import app.tela.ui.theme.Mint
import app.tela.ui.theme.Surface
import app.tela.ui.theme.TextMuted
import app.tela.ui.theme.TextPrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class Result(val outcome: UpdateCheckResult) : UpdateUiState
}

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    val settings = container.settings.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        AppSettings(),
    )

    val versionName: String = runCatching {
        container.appContext.packageManager.getPackageInfo(container.appContext.packageName, 0).versionName
    }.getOrNull() ?: "—"

    @Suppress("DEPRECATION")
    val versionCode: Long = runCatching {
        val info = container.appContext.packageManager.getPackageInfo(container.appContext.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
    }.getOrNull() ?: 0L

    private val _updateUi = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateUi = _updateUi.asStateFlow()

    fun setLanguage(tag: String) {
        viewModelScope.launch {
            container.settings.setLanguage(tag)
            applyLanguage(tag)
        }
    }

    fun setHaptics(on: Boolean) {
        viewModelScope.launch { container.settings.setHaptics(on) }
    }

    fun setVolumeKeys(on: Boolean) {
        viewModelScope.launch { container.settings.setVolumeKeys(on) }
    }

    fun setKeepAwake(on: Boolean) {
        viewModelScope.launch { container.settings.setKeepAwake(on) }
    }

    fun setAutoUpdateCheck(on: Boolean) {
        viewModelScope.launch { container.settings.setAutoUpdateCheck(on) }
    }

    fun setQuality(quality: CastQuality) {
        viewModelScope.launch { container.settings.setQuality(quality) }
    }

    fun checkUpdates() {
        if (_updateUi.value is UpdateUiState.Checking) return
        _updateUi.value = UpdateUiState.Checking
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) { UpdateChecker.check(versionName) }
            _updateUi.value = UpdateUiState.Result(outcome)
        }
    }

    fun dismissUpdate() {
        _updateUi.value = UpdateUiState.Idle
    }
}

@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit = {},
) {
    val vm = telaViewModel { SettingsViewModel(container) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val updateUi by vm.updateUi.collectAsStateWithLifecycle()
    val applicationLanguageTags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    val context = LocalContext.current
    var showNotices by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        PageHeader(title = stringResource(R.string.settings_title), onBack = onBack)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
        ) {
            SectionTitle(stringResource(R.string.settings_general))
            TelaCard(Modifier.fillMaxWidth(), padding = 0) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp)) {
                    Text(stringResource(R.string.settings_language), color = Color(0xFFDBE3F3), fontSize = 14.sp)
                    Segmented(
                        modifier = Modifier.padding(top = 10.dp),
                        options = listOf(
                            stringResource(R.string.settings_follow_system),
                            "中文",
                            "EN",
                        ),
                        selected = when {
                            applicationLanguageTags.startsWith("zh", ignoreCase = true) -> 1
                            applicationLanguageTags.startsWith("en", ignoreCase = true) -> 2
                            else -> 0
                        },
                        onSelect = { index ->
                            vm.setLanguage(
                                when (index) {
                                    1 -> "zh-CN"
                                    2 -> "en"
                                    else -> ""
                                },
                            )
                        },
                    )
                }
                Divider()
                SwitchRow(
                    label = stringResource(R.string.settings_haptics),
                    checked = settings.haptics,
                    onCheckedChange = vm::setHaptics,
                )
                Divider()
                SwitchRow(
                    label = stringResource(R.string.settings_volume_keys),
                    checked = settings.volumeKeys,
                    onCheckedChange = vm::setVolumeKeys,
                )
            }

            SectionTitle(stringResource(R.string.settings_cast))
            TelaCard(Modifier.fillMaxWidth(), padding = 0) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp)) {
                    Text(stringResource(R.string.cast_quality), color = Color(0xFFDBE3F3), fontSize = 14.sp)
                    Segmented(
                        modifier = Modifier.padding(top = 10.dp),
                        options = listOf("720p", "1080p"),
                        selected = if (settings.quality == CastQuality.P1080) 1 else 0,
                        onSelect = { vm.setQuality(if (it == 1) CastQuality.P1080 else CastQuality.P720) },
                    )
                }
                Divider()
                SwitchRow(
                    label = stringResource(R.string.cast_keep_awake),
                    checked = settings.keepAwake,
                    onCheckedChange = vm::setKeepAwake,
                )
            }

            SectionTitle(stringResource(R.string.settings_version_update))
            TelaCard(Modifier.fillMaxWidth(), padding = 0) {
                val versionLabel = "${vm.versionName} (${vm.versionCode})"
                val appName = stringResource(R.string.app_name)
                SettingRow(
                    label = stringResource(R.string.settings_current_version),
                    value = versionLabel,
                    icon = TelaIcons.Copy,
                    iconTint = Color(0xFF8C9DBE),
                    onClick = {
                        copyToClipboard(context, "$appName $versionLabel")
                    },
                )
                Divider()
                val updateValue = updateStatusText(updateUi)
                SettingRow(
                    label = stringResource(R.string.settings_check_update),
                    value = updateValue.first,
                    valueColor = updateValue.second,
                    icon = TelaIcons.ChevronRight,
                    onClick = vm::checkUpdates,
                )
                Divider()
                SwitchRow(
                    label = stringResource(R.string.settings_auto_update),
                    hint = stringResource(R.string.settings_auto_update_hint),
                    checked = settings.autoUpdateCheck,
                    onCheckedChange = vm::setAutoUpdateCheck,
                )
                Divider()
                SettingRow(
                    label = stringResource(R.string.settings_changelog),
                    icon = TelaIcons.External,
                    onClick = { openUrl(context, "${UpdateChecker.releasesPage()}") },
                )
            }

            SectionTitle(stringResource(R.string.settings_about))
            TelaCard(Modifier.fillMaxWidth(), padding = 0) {
                SettingRow(
                    label = stringResource(R.string.settings_github),
                    hint = "github.com/brijoe/Tela",
                    icon = TelaIcons.External,
                    onClick = { openUrl(context, "https://github.com/brijoe/Tela") },
                )
                Divider()
                SettingRow(
                    label = stringResource(R.string.settings_feedback),
                    icon = TelaIcons.External,
                    onClick = { openUrl(context, "https://github.com/brijoe/Tela/issues/new") },
                )
                Divider()
                SettingRow(
                    label = stringResource(R.string.settings_licenses),
                    icon = TelaIcons.ChevronRight,
                    onClick = { showNotices = true },
                )
            }

            Spacer(Modifier.height(20.dp))
        }
    }
    if (showNotices) {
        LicenseDialog(onDismiss = { showNotices = false })
    }
    val result = (updateUi as? UpdateUiState.Result)?.outcome
    if (result != null) {
        UpdateResultDialog(
            outcome = result,
            currentVersion = vm.versionName,
            onOpenUrl = { url -> openUrl(context, url) },
            onDismiss = vm::dismissUpdate,
        )
    }
}

@Composable
private fun updateStatusText(state: UpdateUiState): Pair<String?, Color> {
    val muted = Color(0xFF8491A8)
    return when (state) {
        UpdateUiState.Idle -> null to muted
        UpdateUiState.Checking -> stringResource(R.string.update_checking) to muted
        is UpdateUiState.Result -> when (val outcome = state.outcome) {
            UpdateCheckResult.UpToDate -> stringResource(R.string.update_latest) to muted
            is UpdateCheckResult.UpdateAvailable -> "v${outcome.version}" to Mint
            UpdateCheckResult.NoRelease,
            UpdateCheckResult.RateLimited,
            UpdateCheckResult.NetworkError,
            -> stringResource(R.string.action_retry) to muted
        }
    }
}

@Composable
private fun SettingRow(
    label: String,
    hint: String? = null,
    value: String? = null,
    valueColor: Color = Color(0xFF8491A8),
    icon: ImageVector? = null,
    iconTint: Color = Color(0xFF606D85),
    onClick: (() -> Unit)? = null,
) {
    HapticTap(
        Modifier.fillMaxWidth(),
        enabled = onClick != null,
        onClick = onClick,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, color = Color(0xFFDBE3F3), fontSize = 14.sp)
                if (hint != null) {
                    Text(hint, color = Color(0xFF6B778D), fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
            if (value != null) {
                Text(value, color = valueColor, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
            }
            if (icon != null) {
                Icon(icon, null, tint = iconTint, modifier = Modifier.size(15.dp).padding(start = 5.dp))
            }
        }
    }
}

@Composable
private fun UpdateResultDialog(
    outcome: UpdateCheckResult,
    currentVersion: String,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val title = when (outcome) {
        is UpdateCheckResult.UpdateAvailable -> stringResource(R.string.update_available_title)
        UpdateCheckResult.UpToDate -> stringResource(R.string.update_latest)
        else -> stringResource(R.string.update_failed_title)
    }
    val message = when (outcome) {
        is UpdateCheckResult.UpdateAvailable -> buildString {
            append(stringResource(R.string.update_available_message, currentVersion, outcome.version))
            if (outcome.notes.isNotBlank()) append("\n\n").append(outcome.notes)
        }
        UpdateCheckResult.UpToDate -> stringResource(R.string.update_latest_message, currentVersion)
        UpdateCheckResult.RateLimited -> stringResource(R.string.update_rate_limited)
        UpdateCheckResult.NoRelease -> stringResource(R.string.update_no_release)
        UpdateCheckResult.NetworkError -> stringResource(R.string.update_network_error)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Text(
                message,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = TextPrimary,
                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                val url = when (outcome) {
                    is UpdateCheckResult.UpdateAvailable -> outcome.url
                    else -> UpdateChecker.releasesPage()
                }
                onOpenUrl(url)
                onDismiss()
            }) {
                Text(stringResource(if (outcome is UpdateCheckResult.UpdateAvailable) R.string.update_open else R.string.update_view_releases))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
        containerColor = Surface,
    )
}

private fun copyToClipboard(context: Context, text: String) {
    runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.settings_current_version), text))
        Toast.makeText(context, context.getString(R.string.settings_copy_version), Toast.LENGTH_SHORT).show()
    }
}

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}

@Composable
private fun LicenseDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val notices by produceState<Result<String>?>(null, context) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("third-party-notices.txt").bufferedReader().use { it.readText() }
                    .also { check(it.isNotBlank()) { "third-party-notices.txt is empty" } }
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_licenses)) },
        text = {
            val result = notices
            if (result == null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                }
            } else {
                val text = result.getOrNull() ?: result.exceptionOrNull()?.localizedMessage
                    ?: result.exceptionOrNull()?.javaClass?.simpleName.orEmpty()
                Text(
                    text = text,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    color = if (result.isSuccess) TextPrimary else Danger,
                    fontSize = 12.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
        containerColor = Surface,
    )
}

@Composable
private fun Divider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Color(0x0DFFFFFF)),
    )
}
