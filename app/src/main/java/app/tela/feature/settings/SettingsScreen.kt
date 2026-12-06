package app.tela.feature.settings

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tela.AppContainer
import app.tela.R
import app.tela.core.model.AppSettings
import app.tela.core.model.CastQuality
import app.tela.core.model.TvDevice
import app.tela.ui.PageHeader
import app.tela.ui.HapticTap
import app.tela.ui.SectionTitle
import app.tela.ui.Segmented
import app.tela.ui.SwitchRow
import app.tela.ui.TelaCard
import app.tela.ui.TelaIcons
import app.tela.ui.applyLanguage
import app.tela.ui.telaViewModel
import app.tela.ui.theme.Danger
import app.tela.ui.theme.Ink
import app.tela.ui.theme.Line
import app.tela.ui.theme.Mint
import app.tela.ui.theme.Surface
import app.tela.ui.theme.TextMuted
import app.tela.ui.theme.TextPrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    val settings = container.settings.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        AppSettings(),
    )

    val devices = container.devices.devices.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList(),
    )

    val currentDevice = container.session.device

    val versionName: String = runCatching {
        container.appContext.packageManager.getPackageInfo(container.appContext.packageName, 0).versionName
    }.getOrNull() ?: "—"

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

    fun setQuality(quality: CastQuality) {
        viewModelScope.launch { container.settings.setQuality(quality) }
    }


}

@Composable
fun SettingsScreen(
    container: AppContainer,
    onOpenIr: () -> Unit,
    onManageDevices: () -> Unit = {},
    onBack: () -> Unit = {},
) {
    val vm = telaViewModel { SettingsViewModel(container) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val current by vm.currentDevice.collectAsStateWithLifecycle()
    val applicationLanguageTags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    var showNotices by remember { mutableStateOf(false) }
    val hapticFeedback = app.tela.ui.rememberAppHapticFeedback()
    var hapticTestResult by remember { mutableStateOf<app.tela.ui.AppHapticResult?>(null) }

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
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.settings_language), color = Color(0xFFDBE3F3), fontSize = 14.sp)
                        Text(
                            stringResource(R.string.settings_language_hint),
                            color = Color(0xFF6B778D),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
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
                    hint = stringResource(R.string.settings_haptics_hint),
                    checked = settings.haptics,
                    onCheckedChange = { hapticTestResult = null; vm.setHaptics(it) },
                )
                Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp)) {
                    TextButton(onClick = { hapticTestResult = hapticFeedback(true) }) {
                        Text(stringResource(R.string.haptics_test), fontSize = 14.sp)
                    }
                    hapticTestResult?.let { result ->
                        val message = when (result) {
                            app.tela.ui.AppHapticResult.REQUESTED -> R.string.haptics_test_requested
                            app.tela.ui.AppHapticResult.APP_DISABLED -> R.string.haptics_test_app_disabled
                            app.tela.ui.AppHapticResult.SYSTEM_DISABLED -> R.string.haptics_test_system_disabled
                            app.tela.ui.AppHapticResult.UNAVAILABLE -> R.string.haptics_test_unavailable
                        }
                        Text(stringResource(message), color = TextMuted, fontSize = 12.sp, lineHeight = 18.sp)
                    }
                }
                Divider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenIr)
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.ir_title), color = Color(0xFFDBE3F3), fontSize = 14.sp)
                        Text(
                            stringResource(R.string.ir_entry_desc),
                            color = Color(0xFF6B778D),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Text(stringResource(R.string.ir_entry_action), color = Mint, fontSize = 14.sp)
                }
                Divider()
                SwitchRow(
                    label = stringResource(R.string.settings_volume_keys),
                    hint = stringResource(R.string.settings_volume_keys_hint),
                    checked = settings.volumeKeys,
                    onCheckedChange = vm::setVolumeKeys,
                )
            }

            SectionTitle(stringResource(R.string.settings_devices))
            TelaCard(Modifier.fillMaxWidth(), padding = 0) {
                TextButton(onClick = onManageDevices, modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                    Text(stringResource(R.string.devices_management))
                }
            }

            SectionTitle(stringResource(R.string.settings_cast))
            TelaCard(Modifier.fillMaxWidth(), padding = 0) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.cast_quality), color = Color(0xFFDBE3F3), fontSize = 14.sp)
                        Text(
                            stringResource(R.string.settings_quality_hint),
                            color = Color(0xFF6B778D),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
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

            Spacer(Modifier.height(20.dp))
            Row(
                Modifier.fillMaxWidth().padding(bottom = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(R.string.settings_version, vm.versionName),
                    color = Color(0xFF5F6B80),
                    fontSize = 12.sp,
                )
                TextButton(onClick = { showNotices = true }) {
                    Text(
                        stringResource(R.string.settings_licenses),
                        color = Color(0xFF5F6B80),
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
    if (showNotices) {
        LicenseDialog(onDismiss = { showNotices = false })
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

@Composable
private fun DeviceSettingRow(device: TvDevice, connected: Boolean, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF1B2233))
                .border(1.dp, Line, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(TelaIcons.Tv, null, tint = Color(0xFFB9C9FF), modifier = Modifier.size(16.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(device.name, color = Color(0xFFDBE3F3), fontSize = 14.sp)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                if (connected) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(Mint))
                    Spacer(Modifier.size(4.dp))
                }
                Text(
                    device.host,
                    color = if (connected) Mint else Color(0xFF6B778D),
                    fontSize = 12.sp,
                )
            }
        }
        HapticTap(onClick = onRemove) {
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                Icon(TelaIcons.Trash, null, tint = Danger.copy(alpha = 0.8f), modifier = Modifier.size(17.dp))
            }
        }
    }
}
