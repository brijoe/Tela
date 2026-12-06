package app.tela.feature.share

import android.content.Intent
import android.net.Uri
import android.os.Build
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Receives a share only; no TV operation, provider read, installation or navigation occurs here. */
internal class ShareInbox {
    private val queue = SharedFileQueue()
    private val _state = MutableStateFlow(queue.state)
    val state = _state.asStateFlow()

    @Synchronized
    fun receive(intent: Intent?) {
        if (intent == null || (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE)) return
        val result = runCatching {
            val clipCount = intent.clipData?.itemCount ?: 0
            if (intent.action == Intent.ACTION_SEND_MULTIPLE || clipCount > 1) {
                queue.fail(ShareInputError.MULTIPLE_FILES)
                return@runCatching
            }
            val extra: Uri? = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                (intent.getParcelableExtra<android.os.Parcelable>(Intent.EXTRA_STREAM) as? Uri)
            }
            val clipUri = intent.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri?.toString()
            val payload = sharedFilePayload(intent.action, extra?.toString(), clipUri, clipCount)
            payload.error?.let(queue::fail)
            payload.uri?.let { queue.offer(SharedFileRequest(UUID.randomUUID().toString(), it, intent.type)) }
        }
        if (result.isFailure) queue.fail(ShareInputError.NO_FILE)
        _state.value = queue.state
    }

    @Synchronized fun consume(id: String): Boolean = queue.consume(id).also { _state.value = queue.state }
    @Synchronized fun stageUpload(id: String, name: String, targetKey: String, targetName: String): Boolean =
        queue.stageUpload(id, name, targetKey, targetName).also { _state.value = queue.state }
    @Synchronized fun beginUpload(id: String): Long? = queue.beginUpload(id).also { _state.value = queue.state }
    @Synchronized fun finishUpload(id: String, attemptToken: Long, succeeded: Boolean) {
        queue.finishUpload(id, attemptToken, succeeded)
        _state.value = queue.state
    }
    @Synchronized fun clearUpload(id: String) { queue.clearUpload(id); _state.value = queue.state }
    @Synchronized fun clearError() { queue.clearError(); _state.value = queue.state }

    @Synchronized
    fun expiredAfterProcessDeath() {
        // Never replay an old share/approval merely because an Activity was restored.
        if (queue.state.current == null) queue.fail(ShareInputError.EXPIRED)
        _state.value = queue.state
    }
}
