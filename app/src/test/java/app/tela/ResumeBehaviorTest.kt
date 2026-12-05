package app.tela

import app.tela.core.data.ConnectionHealthPolicy
import app.tela.ui.TvSessionStores
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import org.junit.Assert.*
import org.junit.Test

class ResumeBehaviorTest {
    @Test fun `rapid foreground returns do not run repeated probes`() {
        val policy = ConnectionHealthPolicy()
        assertTrue(policy.shouldCheck("tv-a:1", 1_000))
        assertFalse(policy.shouldCheck("tv-a:1", 1_100))
        assertFalse(policy.shouldCheck("tv-a:1", 8_999))
        assertTrue(policy.shouldCheck("tv-a:1", 9_000))
    }

    @Test fun `different connection gets its own first health check`() {
        val policy = ConnectionHealthPolicy()
        assertTrue(policy.shouldCheck("tv-a:1", 1_000))
        assertTrue(policy.shouldCheck("tv-a:2", 1_001))
        assertTrue(policy.shouldCheck("tv-b:3", 1_002))
    }

    private class PageModel : ViewModel() {
        var cleared = false
        override fun onCleared() { cleared = true }
    }

    @Test fun `same TV session retains page models rather than clearing on reattachment`() {
        val stores = TvSessionStores()
        val first = stores.ownerFor("tv-a:1")
        val page = PageModel()
        first.viewModelStore.put("files", page)
        val restored = stores.ownerFor("tv-a:1")
        assertSame(first, restored)
        assertSame(page, restored.viewModelStore["files"])
        assertFalse(page.cleared)
    }

    @Test fun `real session change clears old models and cannot reuse old target`() {
        val stores = TvSessionStores()
        val old = stores.ownerFor("tv-a:1")
        val page = PageModel()
        old.viewModelStore.put("files", page)
        val next = stores.ownerFor("tv-a:2")
        assertNotSame(old, next)
        assertTrue(page.cleared)
        assertNull(next.viewModelStore["files"])
    }

    @Test fun `finishing activity owner releases the retained session store`() {
        val activity = ViewModelStore()
        val stores = TvSessionStores()
        activity.put("tv-stores", stores)
        val page = PageModel()
        stores.ownerFor("tv-a:1").viewModelStore.put("files", page)
        activity.clear()
        assertTrue(page.cleared)
    }
}
