package app.tela.feature.ir

import android.content.Context
import android.hardware.ConsumerIrManager

enum class IrKey {
    POWER, HOME, MENU, OK, UP, DOWN, LEFT, RIGHT, BACK, VOLUME_UP, VOLUME_DOWN,
}

/**
 * 红外通道：不依赖网络，直接驱动手机的红外发射器。
 * 目前只有小米电视码库，按键是单向的，拿不到电视状态。
 */
class IrController(context: Context) {

    private val manager = context.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager

    val hasEmitter: Boolean
        get() = runCatching { manager?.hasIrEmitter() == true }.getOrDefault(false)

    fun send(key: IrKey): Boolean {
        val ir = manager ?: return false
        if (!hasEmitter) return false
        val frame = when (key) {
            IrKey.POWER -> XiaomiIrCodes.POWER
            IrKey.HOME -> XiaomiIrCodes.HOME
            IrKey.MENU -> XiaomiIrCodes.MENU
            IrKey.OK -> XiaomiIrCodes.OK
            IrKey.UP -> XiaomiIrCodes.UP
            IrKey.DOWN -> XiaomiIrCodes.DOWN
            IrKey.LEFT -> XiaomiIrCodes.LEFT
            IrKey.RIGHT -> XiaomiIrCodes.RIGHT
            IrKey.BACK -> XiaomiIrCodes.BACK
            IrKey.VOLUME_UP -> XiaomiIrCodes.VOLUME_UP
            IrKey.VOLUME_DOWN -> XiaomiIrCodes.VOLUME_DOWN
        }
        val ranges = runCatching { ir.carrierFrequencies }.getOrNull()
        if (ranges != null && ranges.none { 38_000 in it.minFrequency..it.maxFrequency }) return false
        return runCatching {
            ir.transmit(38_000, frame)
            true
        }.getOrDefault(false)
    }
}
