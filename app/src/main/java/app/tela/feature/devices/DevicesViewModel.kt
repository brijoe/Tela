package app.tela.feature.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tela.AppContainer
import app.tela.core.adb.hasLocalNetworkPermission
import app.tela.core.data.DeviceBusyException
import kotlinx.coroutines.Job
import app.tela.core.model.ConnState
import app.tela.core.model.TvDevice
import app.tela.core.model.TvEndpoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class DevicesUi(
    val connecting: Boolean = false,
    val connectingTo: String? = null,
    val connectionRevision: Long = 0,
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
    private var lastTarget: TvDevice? = null
    private var autoConnectConsidered = false
    private var autoConnectAllowed = false
    private var autoConnectJob: Job? = null

    fun setAutoConnectAllowed(allowed: Boolean) {
        autoConnectAllowed = allowed
        if (!allowed) {
            autoConnectJob?.cancel()
            autoConnectJob = null
            return
        }
        if (autoConnectConsidered) return
        autoConnectConsidered = true
        autoConnectJob = viewModelScope.launch {
            val first = container.devices.devices.first().firstOrNull() ?: return@launch
            if (autoConnectAllowed && container.autoConnect && connection.value is ConnState.Idle && !_ui.value.connecting && _ui.value.pendingSwitch == null) connect(first)
        }
    }

    fun connect(device: TvDevice) {
        if (_ui.value.connecting || _ui.value.pendingSwitch != null) return
        if (!hasLocalNetworkPermission(container.appContext)) {
            _ui.update { it.copy(error = container.appContext.getString(app.tela.R.string.connect_perm_body)) }
            return
        }
        lastTarget = device
        _ui.update { it.copy(connecting = true, connectingTo = device.displayName, error = null) }
        viewModelScope.launch {
            try {
                container.deviceManager.connect(device).getOrThrow()
                connected()
            } catch (busy: DeviceBusyException) {
                _ui.update { it.copy(pendingSwitch = device) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { _ui.update { it.copy(error = error.message ?: error.javaClass.simpleName) } }
            finally { _ui.update { it.copy(connecting = false, connectingTo = null) } }
        }
    }

    private fun connected() {
        _ui.update { it.copy(pendingSwitch = null, address = null, error = null, connectionRevision = it.connectionRevision + 1) }
    }

    fun retry() { lastTarget?.let(::connect) }

    fun cancelTasksAndSwitch() {
        val target = _ui.value.pendingSwitch ?: return
        if (_ui.value.connecting) return
        _ui.update { it.copy(connecting = true, connectingTo = target.displayName, error = null) }
        viewModelScope.launch {
            try {
                container.deviceManager.connectAfterCancel(target).getOrThrow()
                connected()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { _ui.update { it.copy(error = error.message ?: error.javaClass.simpleName) } }
            finally { _ui.update { it.copy(connecting = false, connectingTo = null) } }
        }
    }

    fun dismissPending() { _ui.update { it.copy(pendingSwitch = null) } }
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

    fun connectAddress(value: String) {
        val device = _ui.value.address ?: return
        val endpoint = TvEndpoint.parse(value) ?: return
        connect(device.copy(host = endpoint.host, port = endpoint.port))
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
