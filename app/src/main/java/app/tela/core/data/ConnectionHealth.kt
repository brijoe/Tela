package app.tela.core.data

import android.os.SystemClock
import app.tela.core.adb.TvSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

/** Foreground-only health checks leave the page and current session untouched while probing. */
internal class ConnectionHealth(
    private val session: TvSession,
    private val manager: DeviceManager,
    private val scope: CoroutineScope,
) {
    @Volatile private var foreground = false
    private val gate = Mutex()
    private val policy = ConnectionHealthPolicy()

    init {
        scope.launch {
            while (true) {
                delay(20_000)
                if (foreground) check()
            }
        }
    }

    fun setForeground(value: Boolean) {
        foreground = value
        if (value) scope.launch { check() }
    }

    private suspend fun check() {
        if (!foreground || !gate.tryLock()) return
        try {
            val binding = runCatching { session.binding() }.getOrNull() ?: return
            if (!policy.shouldCheck(binding.key, SystemClock.elapsedRealtime())) return
            if (session.probe(binding)) return
            delay(400)
            if (!foreground || !session.matches(binding)) return
            if (session.probe(binding)) return
            if (foreground && session.matches(binding)) manager.recover(binding)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Failed recovery or a running write task is retried on a later foreground check.
        } finally {
            gate.unlock()
        }
    }
}
