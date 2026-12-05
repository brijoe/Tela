package app.tela.feature.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tela.AppContainer
import app.tela.core.data.DeviceBusyException
import app.tela.core.model.TvDevice
import app.tela.core.model.TvEndpoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class DevicesUi(
    val connecting: Boolean = false,
    val error: String? = null,
    val rename: TvDevice? = null,
    val forget: TvDevice? = null,
    val address: TvDevice? = null,
    val pendingSwitch: TvDevice? = null,
)

internal class DevicesViewModel(private val container: AppContainer) : ViewModel() {
    val devices = container.devices.devices.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val connection = container.session.state
    val selected = container.session.device
    val tasks = container.tasks.tasks
    private val _ui = MutableStateFlow(DevicesUi())
    val ui = _ui.asStateFlow()
    private var pendingReady: (() -> Unit)? = null

    fun connect(device: TvDevice, onReady: () -> Unit) {
        if (_ui.value.connecting) return
        _ui.update { it.copy(connecting = true, error = null) }
        viewModelScope.launch {
            try {
                container.deviceManager.connect(device).getOrThrow()
                _ui.update { it.copy(pendingSwitch = null, address = null) }
                pendingReady = null
                onReady()
            } catch (busy: DeviceBusyException) {
                pendingReady = onReady
                _ui.update { it.copy(pendingSwitch = device) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { _ui.update { it.copy(error = error.message ?: error.javaClass.simpleName) } }
            finally { _ui.update { it.copy(connecting = false) } }
        }
    }

    fun cancelTasksAndSwitch() {
        val target = _ui.value.pendingSwitch ?: return
        val ready = pendingReady ?: return
        if (_ui.value.connecting) return
        _ui.update { it.copy(connecting = true) }
        viewModelScope.launch {
            try {
                container.deviceManager.connectAfterCancel(target).getOrThrow()
                pendingReady = null
                _ui.update { it.copy(pendingSwitch = null, address = null) }
                ready()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { _ui.update { it.copy(error = error.message) } }
            finally { _ui.update { it.copy(connecting = false) } }
        }
    }

    fun dismissPending() { pendingReady = null; _ui.update { it.copy(pendingSwitch = null) } }
    fun rename(device: TvDevice?) = _ui.update { it.copy(rename = device) }
    fun forget(device: TvDevice?) = _ui.update { it.copy(forget = device) }
    fun address(device: TvDevice?) = _ui.update { it.copy(address = device) }
    fun dismissError() = _ui.update { it.copy(error = null) }

    fun saveRename(value: String) {
        val device = _ui.value.rename ?: return
        viewModelScope.launch {
            try { container.deviceManager.rename(device, value); rename(null) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { _ui.update { it.copy(error = error.message) } }
        }
    }

    fun connectAddress(value: String, onReady: () -> Unit) {
        val device = _ui.value.address ?: return
        val endpoint = TvEndpoint.parse(value) ?: return
        connect(device.copy(host = endpoint.host, port = endpoint.port), onReady)
    }

    fun confirmForget() {
        val device = _ui.value.forget ?: return
        viewModelScope.launch {
            try { container.deviceManager.forget(device); forget(null) }
            catch (busy: DeviceBusyException) { _ui.update { it.copy(error = container.appContext.getString(app.tela.R.string.devices_tasks_block)) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { _ui.update { it.copy(error = error.message) } }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            try { container.deviceManager.disconnect() }
            catch (busy: DeviceBusyException) { _ui.update { it.copy(error = container.appContext.getString(app.tela.R.string.devices_tasks_block)) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { _ui.update { it.copy(error = error.message) } }
        }
    }
    fun cancelTask(id: String) = container.tasks.cancel(id)
}
