package app.tela

import app.tela.feature.apps.AppFilter
import app.tela.feature.apps.AppsEmptyState
import app.tela.feature.apps.appsEmptyState
import org.junit.Assert.*
import org.junit.Test

class AppsEmptyStateTest {
    private fun state(
        visible: Int = 0,
        catalog: Int = 10,
        read: Boolean = true,
        loading: Boolean = false,
        error: Boolean = false,
        query: String = "",
        filter: AppFilter = AppFilter.ALL,
    ) = appsEmptyState(visible, catalog, read, loading, error, query, filter)

    @Test fun `cached content remains visible while refresh is running or has failed`() {
        assertEquals(AppsEmptyState.CONTENT, state(visible = 3, read = false, loading = true))
        assertEquals(AppsEmptyState.CONTENT, state(visible = 3, read = false, error = true))
    }

    @Test fun `a failed unread catalog is not described as a failed search or empty favorites`() {
        assertEquals(AppsEmptyState.READ_FAILED, state(catalog = 0, read = false, error = true, query = "video"))
        assertEquals(AppsEmptyState.READ_FAILED, state(catalog = 0, read = false, error = true, filter = AppFilter.FAVORITES))
    }

    @Test fun `not read and successfully read empty catalog are distinct states`() {
        assertEquals(AppsEmptyState.NOT_READ, state(catalog = 0, read = false))
        assertEquals(AppsEmptyState.NO_APPS, state(catalog = 0, read = true))
    }

    @Test fun `a query with no matches takes precedence over a filter empty message`() {
        for (filter in AppFilter.entries) {
            assertEquals(AppsEmptyState.QUERY_NO_MATCH, state(query = "missing", filter = filter))
        }
    }

    @Test fun `each filter has its own no-query empty state`() {
        assertEquals(AppsEmptyState.FAVORITES_EMPTY, state(filter = AppFilter.FAVORITES))
        assertEquals(AppsEmptyState.USER_EMPTY, state(filter = AppFilter.USER))
        assertEquals(AppsEmptyState.SYSTEM_EMPTY, state(filter = AppFilter.SYSTEM))
    }

    @Test fun `whitespace query is treated as no search and keeps useful filter advice`() {
        assertEquals(AppsEmptyState.FAVORITES_EMPTY, state(query = "  ", filter = AppFilter.FAVORITES))
    }

    @Test fun `first load with no snapshot shows loading instead of zero apps`() {
        assertEquals(AppsEmptyState.LOADING, state(catalog = 0, read = false, loading = true, query = "movie"))
        assertEquals(AppsEmptyState.LOADING, state(catalog = 0, read = false, loading = true, error = true))
    }

    @Test fun `refresh failure does not invalidate search conclusions from the retained snapshot`() {
        assertEquals(AppsEmptyState.QUERY_NO_MATCH, state(catalog = 8, read = false, error = true, query = "missing"))
        assertEquals(AppsEmptyState.USER_EMPTY, state(catalog = 8, read = false, error = true, filter = AppFilter.USER))
    }

    @Test fun `negative counts cannot become misleading presentation states`() {
        assertThrows(IllegalArgumentException::class.java) { state(visible = -1) }
        assertThrows(IllegalArgumentException::class.java) { state(catalog = -1) }
    }
}
