package app.tela.feature.ir

import app.tela.core.data.RemoteKey

/** Only commands backed by the shipped IR code profile may reach the emitter. */
internal fun irKeyForRemoteKey(code: Int): IrKey? = when (code) {
    RemoteKey.UP -> IrKey.UP
    RemoteKey.DOWN -> IrKey.DOWN
    RemoteKey.LEFT -> IrKey.LEFT
    RemoteKey.RIGHT -> IrKey.RIGHT
    RemoteKey.CENTER -> IrKey.OK
    RemoteKey.BACK -> IrKey.BACK
    RemoteKey.HOME -> IrKey.HOME
    RemoteKey.MENU -> IrKey.MENU
    RemoteKey.POWER -> IrKey.POWER
    RemoteKey.VOLUME_UP -> IrKey.VOLUME_UP
    RemoteKey.VOLUME_DOWN -> IrKey.VOLUME_DOWN
    else -> null
}
