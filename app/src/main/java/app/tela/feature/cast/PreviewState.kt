package app.tela.feature.cast

import app.tela.core.model.CastQuality

internal enum class PreviewPhase { OFF, STARTING, LIVE, INTERRUPTED }

internal data class CastUi(
    val phase: PreviewPhase = PreviewPhase.OFF,
    val error: String? = null,
    val quality: CastQuality = CastQuality.P720,
    val recoveringSurface: Boolean = false,
) {
    val casting: Boolean get() = phase == PreviewPhase.LIVE
    val requested: Boolean get() = phase == PreviewPhase.STARTING || phase == PreviewPhase.LIVE

    fun detached(recoveringSurface: Boolean = false): CastUi =
        if (requested) copy(phase = PreviewPhase.STARTING, recoveringSurface = recoveringSurface) else this
}
