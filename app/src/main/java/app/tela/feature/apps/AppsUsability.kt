package app.tela.feature.apps

import kotlin.math.floor
import kotlin.math.max

internal data class AppsGridLayout(
    val columns: Int,
    val minimumTileWidthDp: Float,
    val cellWidthDp: Float,
)

/** Width is the content area after page padding; labels grow with the system font scale. */
internal fun appsGridLayout(widthDp: Float, fontScale: Float, spacingDp: Float = 10f): AppsGridLayout {
    require(widthDp.isFinite() && widthDp > 0f)
    require(fontScale.isFinite() && fontScale > 0f)
    require(spacingDp.isFinite() && spacingDp >= 0f)
    // 66dp is the icon width; 72dp keeps four columns on a 360dp-wide phone with a small margin.
    val minimum = max(66f, 72f * fontScale.coerceAtLeast(1f))
    val columns = floor((widthDp + spacingDp) / (minimum + spacingDp)).toInt().coerceAtLeast(1)
    val cellWidth = (widthDp - spacingDp * (columns - 1)) / columns
    return AppsGridLayout(columns, minimum, cellWidth)
}

internal enum class AppsEmptyState {
    CONTENT, LOADING, NOT_READ, READ_FAILED, NO_APPS, QUERY_NO_MATCH,
    FAVORITES_EMPTY, USER_EMPTY, SYSTEM_EMPTY,
}

/** Unknown/failed catalogs take precedence over search/filter conclusions. */
internal fun appsEmptyState(
    visibleCount: Int,
    catalogCount: Int,
    catalogRead: Boolean,
    loading: Boolean,
    hasError: Boolean,
    query: String,
    filter: AppFilter,
): AppsEmptyState {
    require(visibleCount >= 0 && catalogCount >= 0)
    if (visibleCount > 0) return AppsEmptyState.CONTENT
    if (catalogCount == 0) {
        return when {
            loading -> AppsEmptyState.LOADING
            hasError -> AppsEmptyState.READ_FAILED
            !catalogRead -> AppsEmptyState.NOT_READ
            else -> AppsEmptyState.NO_APPS
        }
    }
    if (query.isNotBlank()) return AppsEmptyState.QUERY_NO_MATCH
    return when (filter) {
        AppFilter.FAVORITES -> AppsEmptyState.FAVORITES_EMPTY
        AppFilter.USER -> AppsEmptyState.USER_EMPTY
        AppFilter.SYSTEM -> AppsEmptyState.SYSTEM_EMPTY
        AppFilter.ALL -> AppsEmptyState.NO_APPS
    }
}

internal class AppLaunchToken internal constructor(
    val id: Long,
    val bindingKey: String,
    val packageName: String,
)

/** A serial, target-bound admission gate. It never queues launches or revives after clear(). */
internal class AppLaunchGate {
    private var bindingKey: String? = null
    private var current: AppLaunchToken? = null
    private var nextId = 0L
    private var cleared = false

    @Synchronized
    fun bind(target: String?) {
        if (cleared || target == bindingKey) return
        bindingKey = target
        current = null
    }

    @Synchronized
    fun begin(target: String, packageName: String): AppLaunchToken? {
        if (cleared || target != bindingKey || current != null) return null
        return AppLaunchToken(++nextId, target, packageName).also { current = it }
    }

    @Synchronized
    fun owns(token: AppLaunchToken): Boolean =
        !cleared && bindingKey == token.bindingKey && current === token

    @Synchronized
    fun finish(token: AppLaunchToken): Boolean {
        if (!owns(token)) return false
        current = null
        return true
    }

    @Synchronized
    fun clear() {
        cleared = true
        current = null
        bindingKey = null
    }
}
