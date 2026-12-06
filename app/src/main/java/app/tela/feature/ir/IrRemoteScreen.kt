package app.tela.feature.ir

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tela.R
import app.tela.feature.remote.remoteLayout
import app.tela.feature.remote.remoteUtilityCompact
import app.tela.ui.HeaderAction
import app.tela.ui.PageHeader
import app.tela.ui.RemoteControlActions
import app.tela.ui.RemoteControlPad
import app.tela.ui.RemoteNavigationKeys
import app.tela.ui.RemoteUtilityKeys
import app.tela.ui.TelaBackground
import app.tela.ui.TelaCard
import app.tela.ui.TelaIcons
import app.tela.ui.theme.Surface
import app.tela.ui.theme.TextMuted
import app.tela.ui.theme.TextPrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

@Composable
fun IrRemoteScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val controller = remember(appContext) { IrController(appContext) }
    val hasIr = controller.hasEmitter
    val scope = rememberCoroutineScope()
    val sendLock = remember { Mutex() }
    var showHelp by remember { mutableStateOf(false) }

    val sendKey: suspend (Int) -> Unit = remember(controller, context, sendLock) {
        { code ->
            val key = irKeyForRemoteKey(code)
            if (key != null) {
                // Do not queue a second key behind an in-flight IR frame. The
                // suspending caller still waits for its own transmit to finish.
                val sent: Boolean? = withContext(Dispatchers.IO) {
                    if (!sendLock.tryLock()) return@withContext null
                    try { controller.send(key) } finally { sendLock.unlock() }
                }
                if (sent == false) withContext(Dispatchers.Main.immediate) {
                    Toast.makeText(context, R.string.ir_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    val actions = remember(sendKey, scope) {
        RemoteControlActions(
            sendKey = sendKey,
            onKey = { code -> scope.launch { sendKey(code) } },
            supportsMute = false,
            onKeyboard = null,
        )
    }

    TelaBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            PageHeader(
                title = stringResource(R.string.ir_title),
                subtitle = stringResource(R.string.ir_brand_xiaomi) + " · " + stringResource(R.string.ir_no_network),
                onBack = onBack,
                actions = {
                    HeaderAction(
                        icon = TelaIcons.Info,
                        description = stringResource(R.string.remote_notice),
                        onClick = { showHelp = true },
                    )
                },
            )
            if (!hasIr) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 30.dp),
                ) {
                    TelaCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.ir_no_emitter), color = TextPrimary, fontSize = 14.sp)
                        Text(
                            stringResource(R.string.ir_no_emitter_hint), color = TextMuted,
                            fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            } else {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    if (maxWidth.value <= 0f || maxHeight.value <= 0f) return@BoxWithConstraints
                    val fontScale = LocalDensity.current.fontScale
                    val layout = remoteLayout(
                        width = maxWidth.value,
                        height = maxHeight.value,
                        previewExpanded = false,
                        fontScale = fontScale,
                        hasPreviewEntry = false,
                    )
                    if (layout.landscape) {
                        val utilityHeight = if (remoteUtilityCompact(layout.controlWidth, fontScale)) {
                            layout.utilityRowHeight * 2 + 6f
                        } else layout.utilityRowHeight
                        val contentHeight = maxOf(
                            maxHeight.value, layout.padDiameter + 20f,
                            layout.navigationHeight + utilityHeight + 24f,
                        )
                        val scroll = !layout.fits || contentHeight > maxHeight.value + .5f
                        Column(
                            Modifier.fillMaxSize()
                                .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().height(contentHeight.dp).padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    RemoteControlPad(actions, diameter = layout.padDiameter)
                                }
                                Column(
                                    Modifier.width(layout.controlWidth.dp).height(contentHeight.dp).padding(vertical = 8.dp),
                                    verticalArrangement = Arrangement.SpaceEvenly,
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    RemoteNavigationKeys(actions, height = layout.navigationHeight)
                                    RemoteUtilityKeys(actions, rowHeight = layout.utilityRowHeight)
                                }
                            }
                        }
                    } else {
                        Column(
                            Modifier.fillMaxSize()
                                .then(if (layout.fits) Modifier else Modifier.verticalScroll(rememberScrollState())),
                        ) {
                            Column(
                                Modifier.fillMaxWidth().height(layout.controlsHeight.dp)
                                    .padding(horizontal = 18.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.SpaceEvenly,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                RemoteControlPad(actions, diameter = layout.padDiameter)
                                RemoteNavigationKeys(actions, height = layout.navigationHeight)
                                RemoteUtilityKeys(actions, rowHeight = layout.utilityRowHeight)
                            }
                        }
                    }
                }
            }
        }
    }
    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text(stringResource(R.string.ir_title)) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.ir_brand_note), color = TextPrimary, fontSize = 14.sp)
                    Text(stringResource(R.string.ir_hint), color = TextMuted, fontSize = 14.sp, lineHeight = 21.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { showHelp = false }) { Text(stringResource(R.string.action_close)) }
            },
            containerColor = Surface,
        )
    }
}
