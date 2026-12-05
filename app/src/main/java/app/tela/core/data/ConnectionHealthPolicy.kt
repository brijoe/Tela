package app.tela.core.data

internal class ConnectionHealthPolicy(
    private val minimumIntervalMs: Long = 8_000,
) {
    private var bindingKey: String? = null
    private var lastCheckMs: Long? = null

    fun shouldCheck(key: String, nowMs: Long): Boolean {
        if (bindingKey != key) {
            bindingKey = key
            lastCheckMs = nowMs
            return true
        }
        val previous = lastCheckMs
        if (previous != null && nowMs - previous < minimumIntervalMs) return false
        lastCheckMs = nowMs
        return true
    }
}
