package app.tela.core.data

import android.os.SystemClock
import app.tela.core.adb.TvSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

internal enum class ControlLinkPhase { ONLINE, RESTORING, WAITING_FOR_TASK, UNAVAILABLE }
internal data class ControlLinkStatus(val bindingKey: String? = null, val phase: ControlLinkPhase = ControlLinkPhase.ONLINE)

/** Health recovery is transport maintenance, not a logical TV switch or navigation event. */
internal class ConnectionHealth(
    private val session: TvSession,
    private val manager: DeviceManager,
    private val scope: CoroutineScope,
) {
    @Volatile private var foreground = false
    private val gate = Mutex()
    private val policy = ConnectionHealthPolicy()
    private val _status = MutableStateFlow(ControlLinkStatus())
    val status = _status.asStateFlow()

    init {
        scope.launch {
            session.state.collect {
                val key = runCatching { session.binding().key }.getOrNull()
                if (_status.value.bindingKey != key) _status.value = ControlLinkStatus(key)
            }
        }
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

    fun retry() { if (foreground) scope.launch { check(force = true) } }

    private suspend fun check(force: Boolean = false) {
        if (!foreground || !gate.tryLock()) return
        try {
            val binding = runCatching { session.binding() }.getOrNull() ?: return
            val allowed = policy.shouldCheck(binding.key, SystemClock.elapsedRealtime())
            if (!force && !allowed) return
            if (session.probe(binding)) {
                if (session.matches(binding)) _status.value = ControlLinkStatus(binding.key)
                return
            }
            delay(400)
            if (!foreground || !session.matches(binding)) return
            if (session.probe(binding)) {
                _status.value = ControlLinkStatus(binding.key)
                return
            }
            _status.value = ControlLinkStatus(binding.key, ControlLinkPhase.RESTORING)
            try {
                val restored = manager.recover(binding)
                if (restored && session.matches(binding)) _status.value = ControlLinkStatus(binding.key)
            } catch (busy: DeviceBusyException) {
                if (session.matches(binding)) _status.value = ControlLinkStatus(binding.key, ControlLinkPhase.WAITING_FOR_TASK)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (session.matches(binding)) _status.value = ControlLinkStatus(binding.key, ControlLinkPhase.UNAVAILABLE)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* The next foreground check can re-evaluate without tearing down the page. */ }
        finally { gate.unlock() }
    }
}
