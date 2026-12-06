package app.tela.feature.remote

internal data class RemoteLayout(
    val landscape: Boolean,
    val compact: Boolean,
    val padDiameter: Float,
    val controlWidth: Float,
    val previewWidth: Float,
    val previewHeight: Float,
    val navigationHeight: Float,
    val utilityRowHeight: Float,
    val controlsHeight: Float,
    val inlineAvailable: Boolean,
    val fits: Boolean,
)

internal fun remoteUtilityCompact(width: Float, fontScale: Float = 1f): Boolean = width < 280f || fontScale > 1.5f

/** Inputs are the body bounds AFTER the fixed header and system/tab insets. */
internal fun remoteLayout(
    width: Float, height: Float, previewExpanded: Boolean, fontScale: Float = 1f,
    hasPreviewEntry: Boolean = true,
    fullscreen: Boolean = false,
): RemoteLayout {
    require(width > 0 && height > 0 && fontScale > 0)
    val scale = fontScale.coerceAtLeast(1f)
    val landscape = width > height && width >= 560f
    val compact = height < 620f
    val nav = ((if (compact) 48f else 56f) + (scale - 1f) * 12).coerceAtMost(76f)
    val row = ((if (compact) 48f else 52f) + (scale - 1f) * 10).coerceAtMost(72f)
    if (landscape) {
        val controlWidth = minOf(300f, width * .4f).coerceAtLeast(280f)
        val utilityHeight = if (remoteUtilityCompact(controlWidth, scale)) row * 2 + 6 else row
        val pad = if (previewExpanded) {
            minOf(220f, controlWidth - 16f, height - nav - utilityHeight - 32f).coerceAtLeast(168f)
        } else {
            minOf(288f, height - 20f, width - controlWidth - 48f).coerceAtLeast(168f)
        }
        val previewWidth = minOf((width - controlWidth - 48f).coerceAtLeast(0f), ((height - 48f).coerceAtLeast(0f)) * 16 / 9)
        val entryHeight = if (!previewExpanded && hasPreviewEntry) 52f else 0f
        val fits = if (previewExpanded) pad + nav + utilityHeight + 24f <= height
            else pad + 20f <= height && entryHeight + nav + utilityHeight + 24f <= height
        return RemoteLayout(true, true, pad, controlWidth, previewWidth, previewWidth * 9 / 16 + 48f, nav, row, height, true, fits)
    }
    val innerWidth = (width - 36f).coerceAtLeast(0f)
    val utilityHeight = if (remoteUtilityCompact(innerWidth, scale)) row * 2 + 6 else row
    val maxPreview = height - (184f + nav + utilityHeight + 56f)
    val inlineAvailable = innerWidth >= 200f && (maxPreview >= 170f || fullscreen)
    // Fullscreen may rotate back to a short portrait window: retain the video and scroll controls.
    val previewBudget = if (fullscreen) maxPreview.coerceAtLeast(170f) else maxPreview
    val previewHeight = if (previewExpanded && inlineAvailable) minOf(innerWidth * 9 / 16 + 60f, previewBudget)
        else if (hasPreviewEntry) 52f else 0f
    val availableControlsHeight = height - previewHeight
    val pad = minOf(innerWidth, availableControlsHeight - nav - utilityHeight - 56f).coerceAtLeast(168f)
    val controlsHeight = maxOf(availableControlsHeight, pad + nav + utilityHeight + 56f)
    val previewWidth = if (previewExpanded && inlineAvailable) minOf(innerWidth, (previewHeight - 60f) * 16 / 9) else 0f
    return RemoteLayout(false, compact, pad, width, previewWidth, previewHeight, nav, row, controlsHeight, inlineAvailable, pad <= innerWidth && previewHeight + controlsHeight <= height + .5f)
}
