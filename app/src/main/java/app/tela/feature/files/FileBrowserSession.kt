package app.tela.feature.files

/** One initial read per TV session. Returning to the page never schedules refreshes. */
internal class FileBrowserSession(restoredFromMemory: Boolean = false) {
    private var initialReadStarted = restoredFromMemory
    fun beginInitialRead(): Boolean {
        if (initialReadStarted) return false
        initialReadStarted = true
        return true
    }
    fun interruptedBeforeResult(hasResultOrError: Boolean) {
        if (!hasResultOrError) initialReadStarted = false
    }
}
