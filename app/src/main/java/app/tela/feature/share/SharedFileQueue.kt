package app.tela.feature.share

import java.net.URI

internal enum class ShareInputError { NO_FILE, MULTIPLE_FILES, UNSUPPORTED_URI, QUEUE_FULL, EXPIRED }

internal data class SharedFileRequest(val id: String, val uri: String, val mimeType: String?)
internal data class SharedUploadRequest(
    val id: String, val uri: String, val name: String,
    val targetKey: String, val targetName: String, val inProgress: Boolean = false,
    val attemptToken: Long? = null,
)
internal data class ShareInboxState(
    val items: List<SharedFileRequest> = emptyList(),
    val upload: SharedUploadRequest? = null,
    val error: ShareInputError? = null,
    val errorRevision: Long = 0,
) {
    val current: SharedFileRequest? get() = items.firstOrNull()
}

/** Only granted document-provider streams are accepted, never arbitrary local paths or links. */
internal fun isSharedContentUri(value: String): Boolean = runCatching {
    if (value.length !in 1..8192 || value.any { it.isISOControl() }) return@runCatching false
    val uri = URI(value)
    val authority = uri.authority ?: return@runCatching false
    uri.scheme.equals("content", ignoreCase = true) && !uri.isOpaque && authority.isNotBlank() &&
        authority.none { it.isWhitespace() || it.isISOControl() } &&
        authority.substringAfterLast('@') !in setOf("app.tela", "app.tela.files", "app.tela.fileprovider")
}.getOrDefault(false)

internal data class SharedPayload(val uri: String? = null, val error: ShareInputError? = null)

internal fun sharedFilePayload(action: String?, extraUri: String?, clipUri: String?, clipCount: Int): SharedPayload {
    if (action == "android.intent.action.SEND_MULTIPLE" || clipCount > 1) return SharedPayload(error = ShareInputError.MULTIPLE_FILES)
    if (action != "android.intent.action.SEND") return SharedPayload(error = ShareInputError.NO_FILE)
    val selected = extraUri ?: clipUri ?: return SharedPayload(error = ShareInputError.NO_FILE)
    return if (isSharedContentUri(selected)) SharedPayload(uri = selected)
    else SharedPayload(error = ShareInputError.UNSUPPORTED_URI)
}

internal fun isSharedApk(name: String, mimeType: String?): Boolean =
    name.endsWith(".apk", ignoreCase = true) || mimeType?.substringBefore(';')?.trim()
        .equals("application/vnd.android.package-archive", ignoreCase = true)

/** In-memory inbox: approval, grants and target bindings are never restored after process death. */
internal class SharedFileQueue(private val capacity: Int = 8) {
    init { require(capacity > 0) }
    var state = ShareInboxState()
        private set
    private var nextAttemptToken = 0L

    fun fail(error: ShareInputError) {
        state = state.copy(error = error, errorRevision = state.errorRevision + 1)
    }

    fun offer(request: SharedFileRequest): Boolean {
        if (!isSharedContentUri(request.uri)) { fail(ShareInputError.UNSUPPORTED_URI); return false }
        if (state.items.size >= capacity) { fail(ShareInputError.QUEUE_FULL); return false }
        if (state.items.any { it.id == request.id }) return false
        state = state.copy(items = state.items + request, error = null)
        return true
    }

    fun consume(id: String): Boolean {
        if (state.current?.id != id || state.upload?.inProgress == true) return false
        state = state.copy(items = state.items.drop(1), upload = null, error = null)
        return true
    }

    fun stageUpload(id: String, name: String, targetKey: String, targetName: String): Boolean {
        val item = state.current?.takeIf { it.id == id } ?: return false
        if (name.isBlank() || targetKey.isBlank() || state.upload?.inProgress == true) return false
        state = state.copy(upload = SharedUploadRequest(id, item.uri, name, targetKey, targetName), error = null)
        return true
    }

    fun beginUpload(id: String): Long? {
        val upload = state.upload?.takeIf { it.id == id && state.current?.id == id && !it.inProgress } ?: return null
        val token = ++nextAttemptToken
        state = state.copy(upload = upload.copy(inProgress = true, attemptToken = token))
        return token
    }

    fun finishUpload(id: String, attemptToken: Long, succeeded: Boolean) {
        val upload = state.upload?.takeIf {
            it.id == id && state.current?.id == id && it.inProgress && it.attemptToken == attemptToken
        } ?: return
        state = state.copy(upload = upload.copy(inProgress = false, attemptToken = null))
        if (succeeded) consume(id)
    }

    fun clearUpload(id: String) {
        if (state.upload?.id == id && state.upload?.inProgress != true) state = state.copy(upload = null)
    }

    fun clearError() { state = state.copy(error = null) }
}
