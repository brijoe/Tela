package app.tela.feature.files

/** One initial read per TV session. Returning to the page never schedules refreshes. */
internal class FileBrowserSession(restoredFromMemory: Boolean = false) {
    private var initialReadStarted = restoredFromMemory
    private var contentVersion = 0L

    fun contentChanged() { contentVersion++ }
    fun captureReadVersion(): Long = contentVersion
    fun acceptsReadResult(version: Long): Boolean = version == contentVersion
    fun beginInitialRead(): Boolean {
        if (initialReadStarted) return false
        initialReadStarted = true
        return true
    }
    fun interruptedBeforeResult(hasResultOrError: Boolean) {
        if (!hasResultOrError) initialReadStarted = false
    }
}
