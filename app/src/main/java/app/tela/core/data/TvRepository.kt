package app.tela.core.data

import app.tela.core.adb.TvSession
import java.util.Locale
import kotlinx.coroutines.ensureActive

object RemoteKey {
    const val UP = 19
    const val DOWN = 20
    const val LEFT = 21
    const val RIGHT = 22
    const val CENTER = 23
    const val BACK = 4
    const val HOME = 3
    const val MENU = 82
    const val POWER = 26
    const val VOLUME_UP = 24
    const val VOLUME_DOWN = 25
    const val MUTE = 164
}

internal class TvRepository(
    private val session: TvSession,
    private val fastKey: suspend (Int, app.tela.core.adb.TvBinding) -> Boolean,
    private val tasks: DeviceTaskRegistry,
    private val pasteText: suspend (String, app.tela.core.adb.TvBinding) -> Unit,
) {
    private val keyLock = kotlinx.coroutines.sync.Mutex()

    suspend fun key(code: Int, binding: app.tela.core.adb.TvBinding = session.binding()) {
        val queuedAt = android.os.SystemClock.elapsedRealtime()
        keyLock.lock()
        try {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (android.os.SystemClock.elapsedRealtime() - queuedAt > 250) return
            check(session.matches(binding)) { "TV changed; key cancelled" }
            if (!fastKey(code, binding)) session.shellBound(binding, "input keyevent $code")
        } finally {
            keyLock.unlock()
        }
    }

    suspend fun text(
        value: String,
        binding: app.tela.core.adb.TvBinding = session.binding(),
        clipboardConsent: Boolean = false,
    ) {
        validateTvPaste(value, clipboardConsent)
        tasks.run(binding, "Text input") {
            pasteText(value, binding)
        }
    }

    suspend fun launch(packageName: String, activity: String, binding: app.tela.core.adb.TvBinding = session.binding()) {
        require(packageName.matches(Regex("[A-Za-z0-9_.]+")))
        require(activity.matches(Regex("[A-Za-z0-9_.$]+")))
        val result = session.shellBound(binding, "am start -n '$packageName/$activity'")
        check(!result.contains("Error:", true) && !result.contains("Exception", true)) { result.trim() }
    }

    suspend fun forceStop(packageName: String, binding: app.tela.core.adb.TvBinding = session.binding()) {
        require(packageName.matches(Regex("[A-Za-z0-9_.]+")))
        tasks.run(binding, packageName) { session.shellBound(binding, "am force-stop $packageName") }
    }

    suspend fun clearData(packageName: String, binding: app.tela.core.adb.TvBinding = session.binding()) {
        require(packageName.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*")))
        tasks.run(binding, packageName) {
            val result = session.shellBound(binding, "pm clear $packageName")
            check(result.trim() == "Success") { result.trim().ifBlank { "TV did not confirm data was cleared" } }
        }
    }

    suspend fun uninstall(packageName: String, binding: app.tela.core.adb.TvBinding = session.binding()): Boolean {
        require(packageName.matches(Regex("[A-Za-z0-9_.]+")))
        return tasks.run(binding, packageName) {
            val output = session.shellBound(binding, "pm uninstall --user 0 $packageName")
            check(output.trim() == "Success") { output.trim().ifBlank { "TV did not confirm uninstall" } }
            true
        }
    }



}

object AppLabels {

    private val palette = intArrayOf(
        0xFF6C8CFF.toInt(), 0xFF8A6CFF.toInt(), 0xFF37D6B8.toInt(), 0xFFFF7A6B.toInt(),
        0xFFFFB454.toInt(), 0xFF4FC3F7.toInt(), 0xFF9CCC65.toInt(), 0xFFF06292.toInt(),
    )

    fun initialOf(label: String): String {
        val first = label.trim().firstOrNull() ?: return "?"
        return if (first.code > 127) first.toString() else first.uppercase(Locale.getDefault())
    }

    fun colorFor(packageName: String): Int =
        palette[(packageName.hashCode() and 0x7FFFFFFF) % palette.size]
}
