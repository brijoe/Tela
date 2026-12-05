package app.tela.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import app.tela.R
import app.tela.core.data.ControlLinkPhase
import app.tela.core.data.ControlLinkStatus
import app.tela.ui.theme.*
import app.tela.ui.theme.Surface as SurfaceColor
import kotlinx.coroutines.delay

/** Overlays a persistent page only for slow/failed recovery; a fast socket replacement never flashes UI. */
@Composable
internal fun ConnectionNotice(status: ControlLinkStatus, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    var visible by remember(status) { mutableStateOf(false) }
    LaunchedEffect(status) {
        when (status.phase) {
            ControlLinkPhase.ONLINE -> visible = false
            ControlLinkPhase.RESTORING -> { delay(1_200); visible = true }
            else -> visible = true
        }
    }
    if (!visible) return
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = SurfaceColor, tonalElevation = 4.dp, shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 13.dp, end = 5.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(when (status.phase) {
                    ControlLinkPhase.RESTORING -> R.string.connection_restoring
                    ControlLinkPhase.WAITING_FOR_TASK -> R.string.connection_waiting_task
                    else -> R.string.connection_unavailable
                }),
                modifier = Modifier.weight(1f), color = if (status.phase == ControlLinkPhase.UNAVAILABLE) Danger else TextMuted,
                fontSize = 11.sp, maxLines = 2,
            )
            if (status.phase == ControlLinkPhase.UNAVAILABLE || status.phase == ControlLinkPhase.WAITING_FOR_TASK) TextButton(onClick = onRetry) {
                Text(stringResource(R.string.connection_retry), color = Accent, fontSize = 11.sp)
            }
        }
    }
}
