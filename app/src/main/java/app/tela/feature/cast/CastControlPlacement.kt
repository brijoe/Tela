package app.tela.feature.cast

import app.tela.feature.remote.RemoteLayout
import app.tela.feature.remote.remoteUtilityCompact

/** Logical dp slots; the preview keeps the same parent and composition in every layout. */
internal data class CastControlSlot(val x: Float, val y: Float, val width: Float, val height: Float)

internal data class CastControlPlacement(
    val preview: CastControlSlot,
    val pad: CastControlSlot,
    val navigation: CastControlSlot,
    val utility: CastControlSlot,
    val contentHeight: Float,
    val scroll: Boolean,
) {
    val slots: List<CastControlSlot> get() = listOf(preview, pad, navigation, utility)
}

internal fun castControlPlacement(
    width: Float,
    height: Float,
    layout: RemoteLayout,
    previewExpanded: Boolean,
    fontScale: Float = 1f,
): CastControlPlacement {
    require(width > 0f && height > 0f && fontScale > 0f)
    val controlsWidth = if (layout.landscape) layout.controlWidth else (width - 36f).coerceAtLeast(0f)
    val utilityHeight = if (remoteUtilityCompact(controlsWidth, fontScale)) {
        layout.utilityRowHeight * 2f + 6f
    } else layout.utilityRowHeight
    if (layout.landscape) {
        val leftWidth = (width - controlsWidth - 48f).coerceAtLeast(0f)
        val rightX = width - 16f - controlsWidth
        val firstHeight = if (previewExpanded) layout.padDiameter else 52f
        val contentHeight = maxOf(
            height,
            layout.padDiameter + 20f,
            firstHeight + layout.navigationHeight + utilityHeight + 32f,
        )
        val gap = ((contentHeight - 16f - firstHeight - layout.navigationHeight - utilityHeight) / 4f).coerceAtLeast(0f)
        val firstY = 8f + gap
        val navigationY = firstY + firstHeight + gap
        val utilityY = navigationY + layout.navigationHeight + gap
        val preview = if (previewExpanded) {
            CastControlSlot(16f, 0f, leftWidth, contentHeight)
        } else CastControlSlot(rightX, firstY, controlsWidth, firstHeight)
        val pad = if (previewExpanded) {
            CastControlSlot(rightX + (controlsWidth - layout.padDiameter) / 2f, firstY, layout.padDiameter, layout.padDiameter)
        } else CastControlSlot(16f + (leftWidth - layout.padDiameter) / 2f, (contentHeight - layout.padDiameter) / 2f, layout.padDiameter, layout.padDiameter)
        return CastControlPlacement(
            preview, pad,
            CastControlSlot(rightX, navigationY, controlsWidth, layout.navigationHeight),
            CastControlSlot(rightX, utilityY, controlsWidth, utilityHeight),
            contentHeight,
            !layout.fits || contentHeight > height + .5f,
        )
    }
    val gap = ((layout.controlsHeight - 20f - layout.padDiameter - layout.navigationHeight - utilityHeight) / 4f).coerceAtLeast(0f)
    val padY = layout.previewHeight + 10f + gap
    val navigationY = padY + layout.padDiameter + gap
    val utilityY = navigationY + layout.navigationHeight + gap
    val contentHeight = layout.previewHeight + layout.controlsHeight
    return CastControlPlacement(
        CastControlSlot(18f, 0f, controlsWidth, layout.previewHeight),
        CastControlSlot((width - layout.padDiameter) / 2f, padY, layout.padDiameter, layout.padDiameter),
        CastControlSlot(18f, navigationY, controlsWidth, layout.navigationHeight),
        CastControlSlot(18f, utilityY, controlsWidth, utilityHeight),
        contentHeight,
        !layout.fits || contentHeight > height + .5f,
    )
}
