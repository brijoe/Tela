package app.tela.feature.apps

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import app.tela.R
import app.tela.core.adb.TvBinding
import app.tela.core.adb.TvSession
import app.tela.core.data.*
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class PreparedApk(val binding: TvBinding, val file: File, val summary: ApkPackageSummary)

/** Owns preparation/confirmation independently of the applications list loading state. */
internal class ApkInstallController(
    private val context: Context,
    private val session: TvSession,
    tasks: DeviceTaskRegistry,
    private val scope: CoroutineScope,
    private val onInstalled: (TvBinding) -> Unit,
) {
    private val installer = ApkInstaller(session, tasks)
    private val gate = ApkConfirmationGate<PreparedApk>()
    private val _state = MutableStateFlow(ApkInstallState())
    val state = _state.asStateFlow()
    private var pendingPicker: TvBinding? = null
    private var prepared: PreparedApk? = null
    private var operation: Job? = null
    @Volatile private var operationToken = 0L
    @Volatile private var installationSubmitted = false
    @Volatile private var installationConfirmed = false
    private var operationBinding: TvBinding? = null

    fun beginSelection(binding: TvBinding): Boolean {
        if (_state.value.busy || pendingPicker != null || operation?.isActive == true || !session.matches(binding)) return false
        dismiss()
        installationSubmitted = false
        installationConfirmed = false
        pendingPicker = binding
        return true
    }

    fun pickerCancelled() { pendingPicker = null }

    fun selected(uri: Uri) {
        val target = pendingPicker
        pendingPicker = null
        if (target == null || !session.matches(target)) {
            _state.value = ApkInstallState(ApkInstallPhase.FAILED, detail = context.getString(R.string.apk_target_changed))
            return
        }
        if (_state.value.busy || operation?.isActive == true) return
        val token = ++operationToken
        operationBinding = target
        _state.value = ApkInstallState(ApkInstallPhase.PREPARING)
        operation = scope.launch {
            var file: File? = null
            var handedOff = false
            try {
                val result = withContext(Dispatchers.IO) {
                    val copy = File.createTempFile("tela-apk-confirm-", ".apk", context.cacheDir)
                    file = copy
                    val inputRef = AtomicReference<InputStream?>(null)
                    ApkBlockingDeadline().run(60_000, { runCatching { inputRef.get()?.close() } }) {
                        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        } ?: "APK"
                        val input = checkNotNull(context.contentResolver.openInputStream(uri)) { context.getString(R.string.apk_open_failed) }
                        inputRef.set(input)
                        var count = 0L
                        input.use { source ->
                            copy.outputStream().use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    check(session.matches(target)) { context.getString(R.string.apk_target_changed) }
                                    val read = source.read(buffer)
                                    if (read < 0) break
                                    count += read
                                    check(count <= ApkInstaller.MAX_APK_SIZE) { context.getString(R.string.apk_too_large) }
                                    output.write(buffer, 0, read)
                                    if (operationToken == token && session.matches(target)) _state.update { it.copy(bytes = count) }
                                }
                            }
                        }
                        inputRef.set(null)
                        check(count > 0) { context.getString(R.string.apk_invalid) }
                        val info = checkNotNull(context.packageManager.getPackageArchiveInfo(copy.absolutePath, 0)) { context.getString(R.string.apk_invalid) }
                        val application = info.applicationInfo
                        application?.sourceDir = copy.absolutePath
                        application?.publicSourceDir = copy.absolutePath
                        val appName = runCatching { application?.loadLabel(context.packageManager)?.toString() }.getOrNull()
                            ?.takeIf { it.isNotBlank() } ?: info.packageName
                        check(info.packageName.isNotBlank()) { context.getString(R.string.apk_invalid) }
                        val version = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
                        PreparedApk(target, copy, ApkPackageSummary(appName, info.packageName, info.versionName, version, name.take(200), count, target.device.displayName))
                    }
                }
                currentCoroutineContext().ensureActive()
                check(operationToken == token && session.matches(target)) { context.getString(R.string.apk_target_changed) }
                prepared = result
                gate.stage(target.key, result)
                handedOff = true
                _state.value = ApkInstallState(ApkInstallPhase.AWAITING_CONFIRMATION, result.summary)
            } catch (cancelled: CancellationException) {
                if (operationToken == token) _state.value = ApkInstallState(ApkInstallPhase.CANCELLED)
                throw cancelled
            } catch (failure: Exception) {
                if (operationToken == token && session.matches(target)) _state.value = ApkInstallState(ApkInstallPhase.FAILED, detail = failure.message ?: failure.javaClass.simpleName)
            } finally {
                if (!handedOff) withContext(NonCancellable + Dispatchers.IO) { file?.delete() }
            }
        }
    }

    fun confirm() {
        val candidate = prepared ?: return
        if (_state.value.phase != ApkInstallPhase.AWAITING_CONFIRMATION || operation?.isActive == true) return
        if (!session.matches(candidate.binding)) { cancel(); return }
        val authorized = gate.confirm(candidate.binding.key) ?: return
        prepared = null
        installationSubmitted = false
        installationConfirmed = false
        operationBinding = authorized.binding
        val token = ++operationToken
        _state.value = ApkInstallState(ApkInstallPhase.CONNECTING, authorized.summary)
        operation = scope.launch {
            try {
                installer.install(authorized.file, authorized.binding, authorized.summary.applicationName) { phase, bytes, total ->
                    if (phase == ApkInstallPhase.INSTALLING) installationSubmitted = true
                    if (phase == ApkInstallPhase.SUCCEEDED) installationConfirmed = true
                    if (operationToken == token && session.matches(authorized.binding)) _state.update {
                        it.copy(phase = phase, bytes = bytes, total = total)
                    }
                }
                if (operationToken == token && session.matches(authorized.binding)) {
                    // Catalog refresh runs independently and cannot keep this operation "installing".
                    onInstalled(authorized.binding)
                }
            } catch (cancelled: CancellationException) {
                if (operationToken == token && session.matches(authorized.binding)) _state.update {
                    it.copy(phase = when {
                        installationConfirmed -> ApkInstallPhase.SUCCEEDED
                        installationSubmitted -> ApkInstallPhase.RESULT_UNKNOWN
                        else -> ApkInstallPhase.CANCELLED
                    })
                }
                throw cancelled
            } catch (failure: Exception) {
                if (operationToken == token && session.matches(authorized.binding)) _state.update {
                    it.copy(phase = if (failure is ApkInstallFailure && failure.resultUnknown) ApkInstallPhase.RESULT_UNKNOWN else ApkInstallPhase.FAILED,
                        detail = failure.message ?: failure.javaClass.simpleName)
                }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { authorized.file.delete() }
            }
        }
    }

    fun cancel() {
        pendingPicker = null
        val discarded = gate.discard()
        prepared = null
        discarded?.file?.let { file -> scope.launch(Dispatchers.IO) { file.delete() } }
        operation?.cancel()
        _state.update { it.copy(phase = if (installationSubmitted && it.busy) ApkInstallPhase.RESULT_UNKNOWN else ApkInstallPhase.CANCELLED) }
    }

    fun targetChanged(newKey: String?) {
        val targetKey = prepared?.binding?.key ?: pendingPicker?.key ?: operationBinding?.key
        if (targetKey != null && targetKey != newKey) {
            cancel()
            ++operationToken
            operationBinding = null
            _state.value = ApkInstallState()
        }
    }

    fun dismiss() {
        if (_state.value.busy) return
        _state.value = ApkInstallState()
    }

    fun close() {
        pendingPicker = null
        gate.discard()?.file?.delete()
        prepared = null
        operation?.cancel()
    }
}
