package app.tela.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tela.R
import app.tela.ui.theme.*

/** Shared header hierarchy. System insets are owned by the root, not by individual pages. */
@Composable
internal fun PageHeader(
    title: String,
    modifier: Modifier = Modifier,
    deviceName: String? = null,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    onChooseDevice: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp)
            .padding(start = if (onBack != null) 6.dp else 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) HeaderAction(TelaIcons.Back, stringResource(R.string.action_back), onClick = onBack)
        Column(
            Modifier.weight(1f)
                .then(if (onChooseDevice != null) Modifier.clickable(role = Role.Button, onClick = onChooseDevice) else Modifier)
                .padding(vertical = 2.dp),
        ) {
            Text(
                title, color = TextPrimary, fontSize = if (onBack == null) 24.sp else 20.sp,
                lineHeight = if (onBack == null) 29.sp else 26.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val context = deviceName?.takeIf { it.isNotBlank() } ?: subtitle?.takeIf { it.isNotBlank() }
            if (context != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(context, color = TextMuted, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (deviceName != null && onChooseDevice != null) {
                    Spacer(Modifier.width(4.dp))
                    Icon(TelaIcons.ChevronDown, null, Modifier.size(13.dp), tint = TextMuted)
                }
            }
        }
        actions()
    }
}

@Composable
internal fun HeaderAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    emphasized: Boolean = false,
) {
    HapticTap(Modifier.size(48.dp), enabled = enabled, onClick = onClick) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (emphasized) Box(Modifier.size(36.dp).background(Accent.copy(alpha = if (enabled) .20f else .06f), RoundedCornerShape(12.dp)))
            Icon(icon, description, Modifier.size(21.dp), tint = if (enabled) { if (emphasized) Accent else TextMuted } else TextMuted.copy(alpha = .35f))
        }
    }
}
