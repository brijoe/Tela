package app.tela.feature.ir

/**
 * 小米红外38kHz单帧码，来源为Flipper-IRDB；具体抓取与修正依据见docs/IR_CODES.md。
 * 每帧包含引导对、10个四值脉冲距离符号、结束脉冲和帧间隔。
 */
object XiaomiIrCodes {

    val POWER = intArrayOf(
        985, 605, 587, 589, 587, 1470, 587, 1472, 586, 589, 587, 1471, 586, 589, 586, 1470, 587,
        589, 586, 1472, 586, 1472, 585, 10765
    )

    // Independent MiBox1 capture, third complete frame; symbol signature 0x86086.
    // The TV entry incorrectly duplicated OK (0x860d3) under its Home label.
    val HOME = intArrayOf(
        1066, 519, 641, 1128, 642, 520, 642, 811, 642, 1128, 642, 521,
        641, 521, 641, 1128, 642, 520, 642, 811, 642, 1128, 642, 13046
    )

    val MENU = intArrayOf(
        987, 606, 586, 1176, 588, 589, 586, 883, 586, 1177, 587, 589, 587, 589, 587, 883, 586, 588,
        587, 1176, 588, 1177, 586, 13117
    )

    val OK = intArrayOf(
        987, 606, 586, 1178, 586, 589, 586, 882, 587, 1176, 588, 589, 586, 589, 587, 1472, 585, 883,
        587, 589, 586, 1471, 586, 12529
    )

    val UP = intArrayOf(
        987, 605, 587, 1177, 587, 588, 587, 882, 587, 1176, 588, 588, 587, 588, 587, 882, 587, 883,
        587, 1177, 586, 1470, 587, 13998
    )

    val DOWN = intArrayOf(
        988, 606, 586, 1177, 587, 587, 588, 884, 585, 1176, 588, 589, 586, 588, 587, 883, 586, 1178,
        586, 1176, 588, 589, 586, 13116
    )

    val LEFT = intArrayOf(
        986, 604, 588, 1177, 587, 589, 586, 883, 586, 1178, 586, 589, 586, 590, 586, 1177, 587, 1471,
        586, 883, 587, 883, 586, 12528
    )

    val RIGHT = intArrayOf(
        989, 605, 587, 1176, 587, 588, 588, 883, 586, 1176, 588, 589, 587, 589, 587, 1471, 586, 588,
        587, 589, 587, 1176, 587, 13117
    )

    val BACK = intArrayOf(
        987, 606, 586, 1177, 587, 589, 586, 882, 587, 1176, 587, 588, 588, 589, 587, 882, 587, 1471,
        587, 1177, 586, 882, 587, 12528
    )

    val VOLUME_UP = intArrayOf(
        988, 605, 587, 1176, 588, 589, 586, 882, 587, 1178, 585, 588, 588, 589, 587, 1470, 587, 1175,
        589, 588, 587, 590, 586, 13118
    )

    val VOLUME_DOWN = intArrayOf(
        990, 603, 589, 1175, 589, 587, 588, 882, 587, 1175, 588, 588, 588, 589, 586, 1470, 587, 1471,
        587, 588, 588, 881, 588, 12528
    )
    fun pattern(key: IrKey): IntArray = when (key) {
        IrKey.POWER -> POWER
        IrKey.HOME -> HOME
        IrKey.MENU -> MENU
        IrKey.OK -> OK
        IrKey.UP -> UP
        IrKey.DOWN -> DOWN
        IrKey.LEFT -> LEFT
        IrKey.RIGHT -> RIGHT
        IrKey.BACK -> BACK
        IrKey.VOLUME_UP -> VOLUME_UP
        IrKey.VOLUME_DOWN -> VOLUME_DOWN
    }.copyOf()
}
