package app.tela.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.tela.R
import app.tela.core.data.RemoteKey
import app.tela.feature.remote.remoteUtilityCompact
import app.tela.ui.theme.Line
import app.tela.ui.theme.TextMuted
import app.tela.ui.theme.TextPrimary
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Semantic keys shared by the UI; each transport retains its own sending and target checks. */
internal class RemoteControlActions(
    val sendKey: suspend (Int) -> Unit,
    val onKey: (Int) -> Unit,
    val supportsMute: Boolean = true,
    val onKeyboard: (() -> Unit)? = null,
)

@Composable
internal fun RemoteControlPad(actions: RemoteControlActions, diameter: Float) {
    val keySize = (diameter * .28f).coerceAtLeast(48f).dp
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(diameter.dp).clip(CircleShape)
                .background(Brush.radialGradient(listOf(Color(0xFF253149), Color(0xFF121927))))
                .border(1.dp, Color(0x14FFFFFF), CircleShape),
        ) {
            RemoteRepeatKey(stringResource(R.string.remote_up), { actions.sendKey(RemoteKey.UP) }, Modifier.align(Alignment.TopCenter).size(keySize)) {
                Icon(TelaIcons.ChevronUp, null, Modifier.size(23.dp), tint = Color(0xFFB1BFD7))
            }
            RemoteRepeatKey(stringResource(R.string.remote_down), { actions.sendKey(RemoteKey.DOWN) }, Modifier.align(Alignment.BottomCenter).size(keySize)) {
                Icon(TelaIcons.ChevronDown, null, Modifier.size(23.dp), tint = Color(0xFFB1BFD7))
            }
            RemoteRepeatKey(stringResource(R.string.remote_left), { actions.sendKey(RemoteKey.LEFT) }, Modifier.align(Alignment.CenterStart).size(keySize)) {
                Icon(TelaIcons.ChevronLeft, null, Modifier.size(23.dp), tint = Color(0xFFB1BFD7))
            }
            RemoteRepeatKey(stringResource(R.string.remote_right), { actions.sendKey(RemoteKey.RIGHT) }, Modifier.align(Alignment.CenterEnd).size(keySize)) {
                Icon(TelaIcons.ChevronRight, null, Modifier.size(23.dp), tint = Color(0xFFB1BFD7))
            }
            HapticTap(Modifier.align(Alignment.Center), onClick = { actions.onKey(RemoteKey.CENTER) }) {
                Box(
                    Modifier.size((diameter * .36f).coerceAtLeast(64f).dp).clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color(0xFF415178), Color(0xFF27324C))))
                        .border(1.dp, Color(0x558EABFF), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(TelaIcons.Check, stringResource(R.string.remote_ok), Modifier.size(28.dp), tint = Color(0xFFE6EDFF)) }
            }
        }
    }
}

/** One initial key, then serial repeats; cancelling the gesture stops further repeats. */
@Composable
private fun RemoteRepeatKey(
    label: String,
    onKey: suspend () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) .94f else 1f, tween(100), label = "remoteKeyPress")
    val currentKey by rememberUpdatedState(onKey)
    val pulse = rememberAppHapticFeedback()
    val scope = rememberCoroutineScope()
    Box(
        modifier.scale(scale).clip(CircleShape)
            .background(if (pressed) Color(0x1F9CB0FF) else Color.Transparent)
            .semantics {
                role = Role.Button
                contentDescription = label
                onClick { pulse(false); scope.launch { currentKey() }; true }
            }.pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pulse(false)
                    pressed = true
                    val first = scope.launch(start = CoroutineStart.UNDISPATCHED) { currentKey() }
                    val repeating = scope.launch {
                        delay(320)
                        first.join()
                        while (true) { currentKey(); delay(90) }
                    }
                    try { tryAwaitRelease() } finally {
                        pressed = false
                        repeating.cancel()
                    }
                })
            },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
internal fun RemoteNavigationKeys(actions: RemoteControlActions, height: Float = 48f) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RemoteNavKey(TelaIcons.Back, stringResource(R.string.remote_back), Modifier.weight(1f), height) { actions.onKey(RemoteKey.BACK) }
        RemoteNavKey(TelaIcons.Home, stringResource(R.string.remote_home), Modifier.weight(1f), height) { actions.onKey(RemoteKey.HOME) }
        RemoteNavKey(TelaIcons.Menu, stringResource(R.string.remote_menu), Modifier.weight(1f), height) { actions.onKey(RemoteKey.MENU) }
    }
}

@Composable
private fun RemoteNavKey(icon: ImageVector, label: String, modifier: Modifier, height: Float, onClick: () -> Unit) {
    HapticTap(modifier, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(15.dp))
                .background(Color(0xFF192130)).border(1.dp, Line, RoundedCornerShape(15.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) { Icon(icon, label, Modifier.size(23.dp), tint = Color(0xFFBCC8DC)) }
    }
}

@Composable
internal fun RemoteUtilityKeys(actions: RemoteControlActions, rowHeight: Float = 48f) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (remoteUtilityCompact(maxWidth.value, LocalDensity.current.fontScale)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RemoteVolumeBar(actions, Modifier.fillMaxWidth(), rowHeight)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RemoteUtilityKey(TelaIcons.Power, stringResource(R.string.remote_power), Modifier.weight(1f), Color(0xFFCD928B), rowHeight) { actions.onKey(RemoteKey.POWER) }
                    actions.onKeyboard?.let { keyboard ->
                        RemoteUtilityKey(TelaIcons.Keyboard, stringResource(R.string.remote_keyboard), Modifier.weight(1f), height = rowHeight, onClick = keyboard)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                RemoteUtilityKey(TelaIcons.Power, stringResource(R.string.remote_power), Modifier.width(60.dp), Color(0xFFCD928B), rowHeight) { actions.onKey(RemoteKey.POWER) }
                RemoteVolumeBar(actions, Modifier.weight(1f), rowHeight)
                actions.onKeyboard?.let { keyboard ->
                    RemoteUtilityKey(TelaIcons.Keyboard, stringResource(R.string.remote_keyboard), Modifier.width(60.dp), height = rowHeight, onClick = keyboard)
                }
            }
        }
    }
}

@Composable
private fun RemoteVolumeBar(actions: RemoteControlActions, modifier: Modifier, height: Float) {
    Row(
        modifier.height(height.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xFF171F2E))
            .border(1.dp, Line, RoundedCornerShape(24.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RemoteRepeatKey(stringResource(R.string.remote_volume_down), { actions.sendKey(RemoteKey.VOLUME_DOWN) }, Modifier.weight(1f).height(height.dp)) {
            Icon(TelaIcons.Minus, null, Modifier.size(20.dp), tint = TextPrimary)
        }
        if (actions.supportsMute) HapticTap(Modifier.weight(1f), onClick = { actions.onKey(RemoteKey.MUTE) }) {
            Box(Modifier.fillMaxWidth().height(height.dp), contentAlignment = Alignment.Center) {
                Icon(TelaIcons.Mute, stringResource(R.string.remote_mute), Modifier.size(19.dp), tint = Color(0xFF7A9AAB))
            }
        }
        RemoteRepeatKey(stringResource(R.string.remote_volume_up), { actions.sendKey(RemoteKey.VOLUME_UP) }, Modifier.weight(1f).height(height.dp)) {
            Icon(TelaIcons.Plus, null, Modifier.size(20.dp), tint = TextPrimary)
        }
    }
}

@Composable
private fun RemoteUtilityKey(
    icon: ImageVector, label: String, modifier: Modifier,
    tint: Color = TextMuted, height: Float = 48f, onClick: () -> Unit,
) {
    HapticTap(modifier, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(13.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) { Icon(icon, label, Modifier.size(22.dp), tint = tint) }
    }
}
