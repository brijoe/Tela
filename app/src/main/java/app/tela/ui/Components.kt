package app.tela.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tela.ui.theme.Accent
import app.tela.ui.theme.AccentViolet
import app.tela.ui.theme.Danger
import app.tela.ui.theme.Ink
import app.tela.ui.theme.Line
import app.tela.ui.theme.Mint
import app.tela.ui.theme.Surface
import app.tela.ui.theme.TextMuted
import app.tela.ui.theme.TextPrimary

@Composable
fun TelaBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(Ink)
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(Color(0x4D4A6BD8), Color.Transparent),
                        center = Offset(size.width * 0.5f, -size.height * 0.02f),
                        radius = size.width * 1.15f,
                    ),
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(Color(0x1A37D6B8), Color.Transparent),
                        center = Offset(size.width * 1.05f, size.height * 1.02f),
                        radius = size.width * 0.9f,
                    ),
                )
            },
        content = content,
    )
}

@Composable
fun TelaCard(
    modifier: Modifier = Modifier,
    padding: Int = 14,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Surface)
            .border(1.dp, Line, RoundedCornerShape(22.dp))
            .padding(padding.dp),
        content = content,
    )
}

@Composable
fun SectionTitle(text: String, trailing: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 18.dp, bottom = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 12.sp, color = Color(0xFF7D8AA0), fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp)
        if (trailing != null) {
            Text(trailing, fontSize = 12.sp, color = Color(0xFF5D6A80))
        }
    }
}

@Composable
fun HapticTap(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, label = "press")

    Box(
        modifier
            .scale(scale)
            .clickable(
                interactionSource = interaction,
                enabled = enabled,
                indication = null,
                onClick = {
                    if (enabled) {
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onClick?.invoke()
                    }
                },
            ),
    ) {
        content()
    }
}

@Composable
fun TelaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = true,
    icon: ImageVector? = null,
) {
    val bg = if (primary) {
        Brush.linearGradient(listOf(Accent, AccentViolet))
    } else {
        SolidColor(Color(0x0DFFFFFF))
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .then(if (primary) Modifier else Modifier.border(1.dp, Line, RoundedCornerShape(16.dp)))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) {
                Icon(icon, null, tint = if (primary) Color.White else TextPrimary, modifier = Modifier.size(18.dp))
            }
            Text(
                text,
                color = if (primary) Color.White else TextPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color(0xFFB6C2D8),
    size: Int = 40,
    container: Color = Color(0x0DFFFFFF),
) {
    HapticTap(onClick = onClick) {
        Box(
            modifier
                .size(size.dp)
                .clip(CircleShape)
                .background(container)
                .border(1.dp, Line, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription, tint = tint, modifier = Modifier.size((size * 0.48f).dp))
        }
    }
}

@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(13.dp))
            .background(Color(0x0DFFFFFF))
            .border(1.dp, Color(0x0FFFFFFF), RoundedCornerShape(13.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { index, label ->
            val on = index == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (on) Color(0x476C8CFF) else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    label,
                    fontSize = 10.5.sp,
                    color = if (on) Color(0xFFE2E9FF) else Color(0xFF8B97AD),
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun SwitchRow(
    label: String,
    hint: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 12.5.sp, color = Color(0xFFDBE3F3))
            if (hint != null) Text(hint, fontSize = 9.5.sp, color = Color(0xFF6B778D), modifier = Modifier.padding(top = 2.dp))
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Color(0x8C6C8CFF),
                uncheckedThumbColor = Color(0xFFC3CDE0),
                uncheckedTrackColor = Color(0x1FFFFFFF),
            ),
        )
    }
}

@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(Color(0x0BFFFFFF))
            .border(1.dp, Line, RoundedCornerShape(15.dp))
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Icon(TelaIcons.Search, null, tint = Color(0xFF6F7C92), modifier = Modifier.size(18.dp))
        androidx.compose.foundation.text.BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = TextPrimary, fontSize = 12.5.sp),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(hint, color = Color(0xFF6F7C92), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    inner()
                }
            },
        )
    }
}

@Composable
fun RowScope.TabItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                icon,
                label,
                tint = if (selected) Color(0xFF93ADFF) else Color(0xFF66718A),
                modifier = Modifier.size(22.dp),
            )
            Text(
                label,
                fontSize = 9.5.sp,
                color = if (selected) Color(0xFF93ADFF) else Color(0xFF66718A),
                modifier = Modifier.padding(top = 4.dp),
                maxLines = 1,
            )
        }
    }
}

@Composable
fun TelaTabBar(
    items: List<Triple<ImageVector, String, Boolean>>,
    onSelect: (Int) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xE60B0F16))
            .navigationBarsPadding()
            .padding(start = 10.dp, end = 10.dp, top = 9.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        items.forEachIndexed { index, (icon, label, selected) ->
            TabItem(icon, label, selected) { onSelect(index) }
        }
    }
}

@Composable
fun StatusDot(color: Color = Mint, size: Int = 7) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(color)
            .border(1.dp, Color(0x33FFFFFF), CircleShape),
    )
}

@Composable
fun KeyCap(
    icon: ImageVector? = null,
    text: String? = null,
    label: String? = null,
    modifier: Modifier = Modifier,
    tint: Color = Color(0xFF93A0B6),
    container: Color = Color(0x0AFFFFFF),
    onClick: () -> Unit,
) {
    HapticTap(modifier = modifier, onClick = onClick) {
        Column(
            Modifier
                .fillMaxWidth()
                .height(60.dp)
                .clip(RoundedCornerShape(19.dp))
                .background(container)
                .border(1.dp, Line, RoundedCornerShape(19.dp)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (icon != null) Icon(icon, label, tint = tint, modifier = Modifier.size(20.dp))
            if (text != null) Text(text, color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (label != null) Text(label, color = tint, fontSize = 9.5.sp, modifier = Modifier.padding(top = 5.dp), maxLines = 1)
        }
    }
}

@Composable
fun DangerText(text: String) {
    Text(text, color = Danger, fontSize = 11.sp)
}
