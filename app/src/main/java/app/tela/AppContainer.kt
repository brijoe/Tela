package app.tela

import android.content.Context
import app.tela.core.adb.LanScanner
import app.tela.core.adb.TvSession
import app.tela.core.data.DeviceStore
import app.tela.core.data.SettingsStore
import app.tela.core.data.TvRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 手写依赖容器：v1 不引入 Hilt/KSP，保证构建轻量；要在换 DI 只改这一个文件。
 */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsStore(appContext)
    val devices = DeviceStore(appContext)
    val session = TvSession(appContext)
    internal val shares = app.tela.feature.share.ShareInbox()
    internal val tasks = app.tela.core.data.DeviceTaskRegistry(session::matches)
    internal val devicePreferences = app.tela.core.data.DevicePreferencesStore(appContext)
    internal val fileBrowserMemory = app.tela.core.data.FileBrowserMemory()
    internal val helpers = app.tela.core.data.TvHelpers(appContext, session)
    internal val deviceManager = app.tela.core.data.DeviceManager(
        session, devices, devicePreferences, tasks, scope, fileBrowserMemory,
        onConnected = { autoConnect = true }, onDisconnected = { autoConnect = false },
        onControlRestored = { binding -> scope.launch { helpers.reconnectInput(binding) } },
    )
    internal val connectionHealth = app.tela.core.data.ConnectionHealth(session, deviceManager, scope)
    internal val files = app.tela.core.data.TvFiles(appContext, session, tasks, helpers)
    internal val info = app.tela.core.data.TvInfoRepository(appContext, session)
    internal val repository = TvRepository(session, helpers::sendKey, tasks, helpers::pasteText)
    val scanner = LanScanner(appContext)

    /** 用户主动「添加新电视」时置 false，避免刚断开又被自动连回去。 */
    var autoConnect: Boolean = true

    init {
        helpers.observe(scope)
    }
}
