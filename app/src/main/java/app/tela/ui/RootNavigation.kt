package app.tela.ui

/** Destinations are independent of transport state: disconnected tabs still have their own page. */
internal enum class RootPage {
    REMOTE, APPS, DEVICES, CONNECT, FILES, INFO, DIAGNOSTICS, SETTINGS, SHARE;

    val isMain: Boolean get() = this == REMOTE || this == APPS || this == DEVICES
    val canReturnFromConnection: Boolean get() = isMain || this == SHARE
}

/** Navigation-only state; never retains a television, binding, URI or pending device operation. */
internal data class RootNavigationState(
    val page: RootPage = RootPage.REMOTE,
    val mainTab: RootPage = RootPage.REMOTE,
    val history: List<RootPage> = emptyList(),
    val connectionTarget: RootPage? = null,
) {
    init {
        require(mainTab.isMain) { "The selected tab must be a main destination" }
        require(connectionTarget == null || connectionTarget.canReturnFromConnection) { "Invalid connection destination" }
        require(history.size <= MAX_HISTORY) { "Navigation history exceeds its limit" }
    }

    fun selectTab(target: RootPage): RootNavigationState {
        require(target.isMain) { "Only main destinations can be selected as tabs" }
        return RootNavigationState(page = target, mainTab = target)
    }

    fun open(target: RootPage): RootNavigationState {
        require(!target.isMain && target != RootPage.CONNECT) { "Use a tab selection or requestConnection for this destination" }
        if (page == target) return this
        return copy(page = target, history = pushedHistory(), connectionTarget = null)
    }

    fun requestConnection(target: RootPage): RootNavigationState {
        require(target.canReturnFromConnection) { "Invalid connection destination" }
        return if (page == RootPage.CONNECT) copy(connectionTarget = target)
        else copy(page = RootPage.CONNECT, history = pushedHistory(), connectionTarget = target)
    }

    /** Used by a picker/add dialog that leaves the underlying page visible. */
    fun prepareConnection(target: RootPage): RootNavigationState {
        require(target.canReturnFromConnection) { "Invalid connection destination" }
        return copy(connectionTarget = target)
    }

    fun connectionReady(): RootNavigationState {
        val target = connectionTarget ?: return this
        return if (target.isMain) selectTab(target)
        else copy(page = target, history = history.dropLastWhile { it == target }, connectionTarget = null)
    }

    fun cancelConnection(): RootNavigationState =
        if (connectionTarget == null) this else copy(connectionTarget = null)

    fun back(): RootNavigationState {
        if (history.isNotEmpty()) {
            val destination = history.last()
            return copy(
                page = destination,
                mainTab = if (destination.isMain) destination else mainTab,
                history = history.dropLast(1),
                connectionTarget = null,
            )
        }
        return when {
            !page.isMain -> selectTab(mainTab)
            page != RootPage.REMOTE -> selectTab(RootPage.REMOTE)
            else -> cancelConnection()
        }
    }

    fun savedPages(): List<String> =
        listOf(SAVED_VERSION, page.name, mainTab.name, connectionTarget?.name.orEmpty()) + history.map { it.name }

    private fun pushedHistory(): List<RootPage> = (history + page).takeLast(MAX_HISTORY)

    companion object {
        private const val SAVED_VERSION = "tela-root-navigation-v1"
        private const val HEADER_SIZE = 4
        private const val MAX_HISTORY = 16

        /** Reject corrupt/unknown records rather than throwing through a Compose Saver. */
        fun restore(saved: List<String>): RootNavigationState {
            if (saved.size !in HEADER_SIZE..(HEADER_SIZE + MAX_HISTORY)) return RootNavigationState()
            // A Saver may be restored from an unchecked platform list. Validate
            // its actual element types before casting or interpreting the record.
            val raw: List<*> = saved
            if (raw.any { it !is String }) return RootNavigationState()
            val values = raw.map { it as String }
            if (values[0] != SAVED_VERSION) return RootNavigationState()
            val page = parse(values[1]) ?: return RootNavigationState()
            val mainTab = parse(values[2])?.takeIf { it.isMain } ?: return RootNavigationState()
            val pending = if (values[3].isEmpty()) {
                null
            } else {
                parse(values[3])?.takeIf { it.canReturnFromConnection } ?: return RootNavigationState()
            }
            val history = values.drop(HEADER_SIZE).map { parse(it) ?: return RootNavigationState() }
            return RootNavigationState(page, mainTab, history, pending)
        }

        private fun parse(name: String): RootPage? = RootPage.entries.firstOrNull { it.name == name }
    }
}
