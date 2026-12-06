package app.tela.feature.share

import android.net.Uri
import android.os.CancellationSignal
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tela.AppContainer
import app.tela.R
import app.tela.core.data.ApkBlockingDeadline
import app.tela.core.data.ApkInstallPhase
import app.tela.core.data.TvFilePaths
import app.tela.feature.apps.ApkInstallController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SharedFileUi(
    val id: String? = null,
    val name: String = "",
    val size: Long? = null,
    val apk: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

internal class ShareImportViewModel(private val container: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(SharedFileUi())
    val ui = _ui.asStateFlow()
    private val apkController = ApkInstallController(container.appContext, container.session, container.tasks, viewModelScope) { binding ->
        viewModelScope.launch { if (container.session.matches(binding)) container.helpers.refreshApps() }
    }
    val apkInstall = apkController.state

    init {
        viewModelScope.launch {
            container.shares.state.distinctUntilChangedBy { it.current?.id }.collectLatest { inbox ->
                apkController.targetChanged(null)
                val item = inbox.current
                if (item == null) { _ui.value = SharedFileUi(); return@collectLatest }
                _ui.value = SharedFileUi(id = item.id, loading = true)
                try {
                    val result = withContext(Dispatchers.IO) {
                        val signal = CancellationSignal()
                        ApkBlockingDeadline().run(10_000, signal::cancel) {
                            val resolver = container.appContext.contentResolver
                            val uri = Uri.parse(item.uri)
                            var name: String? = null
                            var size: Long? = null
                            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null, signal)?.use { cursor ->
                                if (cursor.moveToFirst()) {
                                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex).takeIf { it >= 0 }
                                }
                            }
                            val filename = name?.takeIf { it.isNotBlank() && it.length <= 4096 } ?: "shared-file"
                            SharedFileUi(item.id, filename, size, isSharedApk(filename, item.mimeType))
                        }
                    }
                    if (container.shares.state.value.current?.id == item.id) _ui.value = result
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) {
                    if (container.shares.state.value.current?.id == item.id) _ui.value = SharedFileUi(item.id, error = text(R.string.share_read_failed))
                }
            }
        }
        viewModelScope.launch {
            container.session.state.collect {
                apkController.targetChanged(runCatching { container.session.binding().key }.getOrNull())
            }
        }
    }

    private fun text(id: Int) = container.appContext.getString(id)
    private fun currentItem(): SharedFileRequest? = container.shares.state.value.current?.takeIf { it.id == _ui.value.id }
    private fun ready(): Boolean = !_ui.value.loading && _ui.value.name.isNotBlank() && !apkInstall.value.busy &&
        container.shares.state.value.upload?.inProgress != true

    fun install() {
        val item = currentItem() ?: return
        if (!ready() || !_ui.value.apk) return
        val target = runCatching { container.session.binding() }.getOrNull()
        if (target == null) { _ui.value = _ui.value.copy(error = text(R.string.share_connect_first)); return }
        container.shares.clearUpload(item.id)
        if (apkController.beginSelection(target)) apkController.selected(Uri.parse(item.uri))
    }

    fun stageUpload(): Boolean {
        val item = currentItem() ?: return false
        if (!ready()) return false
        val target = runCatching { container.session.binding() }.getOrNull() ?: return false
        val name = runCatching { TvFilePaths.name(_ui.value.name) }.getOrNull()
        if (name == null) { _ui.value = _ui.value.copy(error = text(R.string.share_bad_name)); return false }
        apkController.cancel()
        apkController.dismiss()
        return container.shares.stageUpload(item.id, name, target.key, target.device.displayName)
    }

    fun discard(): Boolean {
        if (apkInstall.value.busy || container.shares.state.value.upload?.inProgress == true) return false
        apkController.cancel()
        apkController.dismiss()
        val item = container.shares.state.value.current
        if (item != null) return container.shares.consume(item.id)
        container.shares.clearError()
        return true
    }

    fun confirmInstall() = apkController.confirm()
    fun cancelInstall() = apkController.cancel()
    fun dismissInstall() {
        val phase = apkInstall.value.phase
        if (phase == ApkInstallPhase.AWAITING_CONFIRMATION) apkController.cancel()
        apkController.dismiss()
        if (phase == ApkInstallPhase.SUCCEEDED || phase == ApkInstallPhase.RESULT_UNKNOWN) {
            container.shares.state.value.current?.id?.let(container.shares::consume)
        }
    }
    override fun onCleared() { apkController.close() }
}
