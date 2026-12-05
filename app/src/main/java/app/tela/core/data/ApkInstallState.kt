package app.tela.core.data

/** No TV mutation is allowed until a prepared package is explicitly confirmed. */
internal enum class ApkInstallPhase {
    IDLE, PREPARING, AWAITING_CONFIRMATION, CONNECTING, UPLOADING, INSTALLING,
    SUCCEEDED, FAILED, CANCELLED, RESULT_UNKNOWN,
}

internal data class ApkPackageSummary(
    val applicationName: String,
    val packageName: String,
    val versionName: String?,
    val versionCode: Long,
    val fileName: String,
    val sizeBytes: Long,
    val targetName: String,
)

internal data class ApkInstallState(
    val phase: ApkInstallPhase = ApkInstallPhase.IDLE,
    val summary: ApkPackageSummary? = null,
    val bytes: Long = 0,
    val total: Long? = null,
    val detail: String? = null,
) {
    val busy: Boolean get() = phase in setOf(ApkInstallPhase.PREPARING, ApkInstallPhase.AWAITING_CONFIRMATION,
        ApkInstallPhase.CONNECTING, ApkInstallPhase.UPLOADING, ApkInstallPhase.INSTALLING)
    val terminal: Boolean get() = phase in setOf(ApkInstallPhase.SUCCEEDED, ApkInstallPhase.FAILED,
        ApkInstallPhase.CANCELLED, ApkInstallPhase.RESULT_UNKNOWN)
}

internal class ApkConfirmationGate<T> {
    private var prepared: Pair<String, T>? = null
    fun stage(targetKey: String, value: T) { check(prepared == null); prepared = targetKey to value }
    fun confirm(targetKey: String): T? {
        val candidate = prepared ?: return null
        prepared = null
        return candidate.second.takeIf { candidate.first == targetKey }
    }
    fun discard(): T? = prepared?.second.also { prepared = null }
}

internal enum class ApkPmResult { SUCCESS, FAILURE, UNKNOWN }
internal fun parseApkPmResult(exitCode: Int, output: String): ApkPmResult {
    val lines = output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    return when {
        lines.any { it.startsWith("Failure [") || it.startsWith("Error:") } -> ApkPmResult.FAILURE
        exitCode == 0 && lines.lastOrNull() == "Success" -> ApkPmResult.SUCCESS
        exitCode != 0 -> ApkPmResult.FAILURE
        else -> ApkPmResult.UNKNOWN
    }
}
