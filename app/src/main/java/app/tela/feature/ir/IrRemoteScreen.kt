package app.tela.feature.ir

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tela.R
import app.tela.ui.HapticTap
import app.tela.ui.TelaBackground
import app.tela.ui.TelaCard
import app.tela.ui.TelaIcons
import app.tela.ui.theme.Accent
import app.tela.ui.theme.Danger
import app.tela.ui.theme.Line
import app.tela.ui.theme.Mint
import app.tela.ui.theme.TextMuted
import app.tela.ui.theme.TextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.navigationBarsPadding

@Composable
fun IrRemoteScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val controller = remember { IrController(context) }
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = app.tela.ui.LocalHapticsEnabled.current
    val hasIr = controller.hasEmitter
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val sendLock = remember { kotlinx.coroutines.sync.Mutex() }
    val send: (IrKey) -> Unit = { key ->
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            if (sendLock.tryLock()) {
                try {
                    val sent = controller.send(key)
                    if (!sent) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        android.widget.Toast.makeText(context, R.string.ir_failed, android.widget.Toast.LENGTH_SHORT).show()
                    }
                } finally { sendLock.unlock() }
            }
        }
        Unit
    }

    TelaBackground {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            app.tela.ui.PageHeader(
                title = stringResource(R.string.ir_title),
                subtitle = stringResource(R.string.ir_no_network),
                onBack = onBack,
            )
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp)) {
            if (!hasIr) {
                Spacer(Modifier.height(30.dp))
                TelaCard(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.ir_no_emitter), color = Color(0xFFFFB4AA), fontSize = 12.5.sp)
                    Text(
                        stringResource(R.string.ir_no_emitter_hint),
                        color = Color(0xFF8B97AD),
                        fontSize = 10.5.sp,
                        modifier = Modifier.padding(top = 6.dp),
                        lineHeight = 15.sp,
                    )
                }
                return@Column
            }

            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x296C8CFF))
                        .border(1.dp, Color(0x6B6C8CFF), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(stringResource(R.string.ir_brand_xiaomi), color = Color(0xFFBAC9FF), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(stringResource(R.string.ir_brand_note), color = Color(0xFF5F6B80), fontSize = 9.5.sp)
            }

            BoxWithConstraints(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                val side = minOf(maxWidth, maxHeight) * 0.9f
                IrDpad(
                    modifier = Modifier.size(side),
                    onKey = { key ->
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        send(key)
                    },
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IrNav(TelaIcons.Back, stringResource(R.string.remote_back), Modifier.weight(1f)) { send(IrKey.BACK) }
                IrNav(TelaIcons.Home, stringResource(R.string.remote_home), Modifier.weight(1f)) { send(IrKey.HOME) }
                IrNav(TelaIcons.Menu, stringResource(R.string.remote_menu), Modifier.weight(1f)) { send(IrKey.MENU) }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IrNav(
                    icon = TelaIcons.Power,
                    label = stringResource(R.string.remote_power),
                    tint = Color(0xFFFF8F80),
                    container = Color(0x17FF7A6B),
                    modifier = Modifier.weight(1f),
                    onClick = { send(IrKey.POWER) },
                )
                IrNav(
                    icon = TelaIcons.Minus,
                    label = stringResource(R.string.remote_volume_down),
                    modifier = Modifier.weight(1f),
                    onClick = { send(IrKey.VOLUME_DOWN) },
                )
                IrNav(
                    icon = TelaIcons.Plus,
                    label = stringResource(R.string.remote_volume_up),
                    modifier = Modifier.weight(1f),
                    onClick = { send(IrKey.VOLUME_UP) },
                )
            }

            Text(
                stringResource(R.string.ir_hint),
                color = Color(0xFF5F6B80),
                fontSize = 9.5.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(bottom = 14.dp),
            )
            }
        }
    }
}

@Composable
private fun IrDpad(modifier: Modifier = Modifier, onKey: (IrKey) -> Unit) {
    Box(
        modifier
            .clip(CircleShape)
            .background(Brush.radialGradient(listOf(Color(0xFF1B2331), Color(0xFF0C1118))))
            .border(1.dp, Color(0x13FFFFFF), CircleShape),
    ) {
        RepeatIrKey(Modifier.align(Alignment.TopCenter).padding(top = 5.dp), IrKey.UP, onKey) {
            Icon(TelaIcons.ChevronUp, null, tint = Color(0xFF9FADC6), modifier = Modifier.size(24.dp))
        }
        RepeatIrKey(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp), IrKey.DOWN, onKey) {
            Icon(TelaIcons.ChevronDown, null, tint = Color(0xFF9FADC6), modifier = Modifier.size(24.dp))
        }
        RepeatIrKey(Modifier.align(Alignment.CenterStart).padding(start = 5.dp), IrKey.LEFT, onKey) {
            Icon(TelaIcons.ChevronLeft, null, tint = Color(0xFF9FADC6), modifier = Modifier.size(24.dp))
        }
        RepeatIrKey(Modifier.align(Alignment.CenterEnd).padding(end = 5.dp), IrKey.RIGHT, onKey) {
            Icon(TelaIcons.ChevronRight, null, tint = Color(0xFF9FADC6), modifier = Modifier.size(24.dp))
        }
        Box(Modifier.align(Alignment.Center)) {
            HapticTap(onClick = { onKey(IrKey.OK) }) {
                Box(
                    Modifier
                        .size(92.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color(0xFF2B3752), Color(0xFF141B27))))
                        .border(1.dp, Color(0x576C8CFF), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TelaIcons.Check, stringResource(R.string.remote_ok), tint = Color(0xFFDFE7FF), modifier = Modifier.size(28.dp))
                }
            }
        }
    }
}

@Composable
private fun RepeatIrKey(
    modifier: Modifier,
    key: IrKey,
    onKey: (IrKey) -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val label = stringResource(when (key) {
        IrKey.UP -> R.string.remote_up
        IrKey.DOWN -> R.string.remote_down
        IrKey.LEFT -> R.string.remote_left
        IrKey.RIGHT -> R.string.remote_right
        else -> R.string.remote_ok
    })
    var pressed by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        if (pressed) {
            onKey(key)
            delay(340)
            while (true) {
                onKey(key)
                delay(120)
            }
        }
    }
    Box(
        modifier
            .size(66.dp)
            .semantics {
                contentDescription = label
                onClick { onKey(key); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                )
            },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
private fun IrNav(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    tint: Color = Color(0xFFAEBBD2),
    container: Color = Color(0x0BFFFFFF),
    onClick: () -> Unit,
) {
    HapticTap(modifier = modifier, onClick = onClick) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(container)
                .border(1.dp, Line, RoundedCornerShape(16.dp)),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(23.dp))
        }
    }
}
