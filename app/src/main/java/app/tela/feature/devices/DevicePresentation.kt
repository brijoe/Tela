package app.tela.feature.devices

import app.tela.core.model.TvDevice

internal fun deviceModelSubtitle(device: TvDevice): String? =
    device.name.takeIf { it.isNotBlank() && !it.equals(device.displayName, ignoreCase = true) }
