package app.tela.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

/** Keeps same-TV page models across Activity recreation; only a real session change replaces them. */
internal class TvSessionStores : ViewModel() {
    private class Owner(val sessionKey: String?) : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
    private var current: Owner? = null

    fun ownerFor(sessionKey: String?): ViewModelStoreOwner {
        val previous = current
        if (previous != null && previous.sessionKey == sessionKey) return previous
        previous?.viewModelStore?.clear()
        return Owner(sessionKey).also { current = it }
    }

    override fun onCleared() {
        current?.viewModelStore?.clear()
        current = null
    }
}
