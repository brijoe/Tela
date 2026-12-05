package app.tela.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tela.R
import app.tela.core.data.HelperPhase
import app.tela.core.data.HelperPreparation
import app.tela.ui.theme.Danger
import app.tela.ui.theme.TextMuted

val LocalHapticsEnabled = staticCompositionLocalOf { true }

@Composable
internal fun HelperStatus(preparation: HelperPreparation) {
    val text = when (preparation.phase) {
        HelperPhase.PREPARING -> stringResource(R.string.helpers_preparing)
        HelperPhase.READING_APPS -> stringResource(R.string.helpers_reading)
        HelperPhase.FAILED -> stringResource(R.string.helpers_failed)
        HelperPhase.READY -> if (preparation.error != null) stringResource(R.string.helpers_key_fallback) else return
        else -> return
    }
    Text(
        text,
        color = if (preparation.phase == HelperPhase.FAILED) Danger else TextMuted,
        fontSize = 11.sp,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}
