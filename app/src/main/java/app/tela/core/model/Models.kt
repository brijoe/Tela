package app.tela.core.model

data class TvDevice(
    val id: String,
    val name: String,
    val host: String,
    val port: Int = 5555,
    val lastSeen: Long = 0L,
    val alias: String? = null,
    val serial: String? = null,
) {
    val displayName: String get() = alias?.takeIf { it.isNotBlank() } ?: name
}

data class TvApp(
    val packageName: String,
    val label: String,
    val initial: String,
    val colorSeed: Int,
    val system: Boolean = false,
    val iconPath: String? = null,
    val launchActivity: String? = null,
)

enum class FailureKind { TIMEOUT, REFUSED, AUTH, AUTH_TIMEOUT, PERMISSION, UNKNOWN }

sealed interface ConnState {
    data object Idle : ConnState
    data object Connecting : ConnState
    data class Connected(val device: TvDevice, val latencyMs: Long) : ConnState
    data class Failed(val kind: FailureKind, val detail: String? = null) : ConnState
}

enum class CastQuality(val label: String, val width: Int, val height: Int, val bitRate: Int) {
    AUTO("auto", 1280, 720, 4_000_000),
    P720("720p", 1280, 720, 4_000_000),
    P1080("1080p", 1920, 1080, 8_000_000),
}

data class AppSettings(
    val languageTag: String = "",
    val quality: CastQuality = CastQuality.P720,
    val frameRate: Int = 30,
    val keepAwake: Boolean = true,
    val haptics: Boolean = true,
    val volumeKeys: Boolean = true,
)

data class NowPlaying(
    val title: String,
    val packageName: String?,
    val playing: Boolean,
)

data class SessionUi(
    val state: ConnState,
    val device: TvDevice?,
    val connectingTo: String? = null,
)
