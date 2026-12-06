package app.tela.ui

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

internal enum class AppHapticResult { REQUESTED, APP_DISABLED, SYSTEM_DISABLED, UNAVAILABLE }

/** Requests touch feedback; a successful request does not prove a physical vibration occurred. */
internal class AppHaptics(private val context: Context) {
    @Suppress("DEPRECATION")
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else context.getSystemService(Vibrator::class.java)

    fun pulse(longPress: Boolean): AppHapticResult {
        return try {
            if (Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) {
                return AppHapticResult.SYSTEM_DISABLED
            }
            val motor = vibrator?.takeIf { it.hasVibrator() } ?: return AppHapticResult.UNAVAILABLE
            val amplitude = if (motor.hasAmplitudeControl()) {
                if (longPress) 230 else 180
            } else VibrationEffect.DEFAULT_AMPLITUDE
            val effect = VibrationEffect.createOneShot(if (longPress) 55L else 32L, amplitude)
            if (Build.VERSION.SDK_INT >= 33) {
                motor.vibrate(effect, VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_TOUCH).build())
            } else {
                @Suppress("DEPRECATION")
                motor.vibrate(effect, AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            }
            AppHapticResult.REQUESTED
        } catch (error: RuntimeException) {
            Log.w("TelaHaptics", "Touch vibration request failed", error)
            AppHapticResult.UNAVAILABLE
        }
    }
}

@Composable
internal fun rememberAppHapticFeedback(): (Boolean) -> AppHapticResult {
    val context = LocalContext.current.applicationContext
    val controller = remember(context) { AppHaptics(context) }
    val enabled by rememberUpdatedState(LocalHapticsEnabled.current)
    return remember(controller) {
        { longPress -> if (enabled) controller.pulse(longPress) else AppHapticResult.APP_DISABLED }
    }
}
