package app.tela.core.adb

import app.tela.core.model.TvDevice

internal data class TvBinding(val generation: Long, val device: TvDevice) {
    val key: String get() = "${device.id}:$generation"
}
