package app.tela.core.data

import app.tela.core.adb.TvSession
import app.tela.core.model.ConnState
import app.tela.core.model.TvDevice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async

internal class DeviceManager(
    private val session: TvSession,
    private val devices: DeviceStore,
    private val preferences: DevicePreferencesStore,
    private val tasks: DeviceTaskRegistry,
    private val operationScope: CoroutineScope,
    private val browserMemory: FileBrowserMemory,
    private val onConnected: () -> Unit,
    private val onDisconnected: () -> Unit,
    private val onControlRestored: (app.tela.core.adb.TvBinding) -> Unit = {},
) {
    suspend fun connect(device: TvDevice): Result<Unit> {
        val current = (session.state.value as? ConnState.Connected)?.device
        if (current?.id == device.id && current.host == device.host && current.port == device.port) return Result.success(Unit)
        return operationScope.async { tasks.switching { connectUnlocked(device) } }.await()
    }

    suspend fun connectAfterCancel(device: TvDevice): Result<Unit> =
        operationScope.async { tasks.cancelAndSwitch { connectUnlocked(device) } }.await()

    private suspend fun connectUnlocked(device: TvDevice): Result<Unit> {
        onDisconnected()
        session.disconnect()
        val saved = devices.devices.first().firstOrNull { it.id == device.id }
        val selected = device.copy(alias = device.alias ?: saved?.alias)
        val result = session.connect(selected)
        if (result.isSuccess) {
            val connected = session.device.value ?: selected
            devices.upsert(connected.copy(lastSeen = System.currentTimeMillis()))
            onConnected()
        }
        return result
    }

    suspend fun recover(binding: app.tela.core.adb.TvBinding): Boolean = tasks.switching {
        if (!session.matches(binding)) return@switching false
        session.repairControl(binding).getOrThrow()
        if (session.matches(binding)) onControlRestored(binding)
        true
    }

    suspend fun disconnect() = tasks.switching {
        onDisconnected()
        session.disconnect()
    }

    suspend fun rename(device: TvDevice, name: String) {
        devices.rename(device.id, name)
        session.updateAlias(device.id, name.trim())
    }

    suspend fun forget(device: TvDevice) = tasks.switching {
        if (session.device.value?.id == device.id) {
            onDisconnected()
            session.disconnect()
        }
        devices.remove(device.id)
        preferences.remove(device.id)
        browserMemory.forget(device.id)
    }
}
