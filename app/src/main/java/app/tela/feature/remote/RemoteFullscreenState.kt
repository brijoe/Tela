package app.tela.feature.remote

/** Fullscreen is explicit user state, independent of layout dimensions or device sensors. */
internal data class RemoteFullscreenState(
    val active: Boolean = false,
    val returnPortrait: Boolean = true,
    val hasEntered: Boolean = false,
) {
    val requestedPortrait: Boolean?
        get() = when {
            active -> false
            hasEntered -> returnPortrait
            else -> null
        }

    fun enter(currentPortrait: Boolean): RemoteFullscreenState =
        RemoteFullscreenState(active = true, returnPortrait = currentPortrait, hasEntered = true)

    fun exit(): RemoteFullscreenState = if (active) copy(active = false) else this

    fun save(): List<Boolean> = listOf(active, returnPortrait, hasEntered)

    companion object {
        /** Validate unchecked platform records before unboxing Boolean elements. */
        fun restore(saved: List<Boolean>): RemoteFullscreenState {
            val raw: List<*> = saved
            if (raw.size != 3 || raw.any { it !is Boolean }) return RemoteFullscreenState()
            val active = raw[0] as Boolean
            val returnPortrait = raw[1] as Boolean
            val hasEntered = raw[2] as Boolean
            if (!hasEntered && (active || !returnPortrait)) return RemoteFullscreenState()
            return RemoteFullscreenState(active, returnPortrait, hasEntered)
        }
    }
}
