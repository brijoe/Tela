package app.tela

import app.tela.core.data.RemoteKey
import app.tela.feature.ir.IrKey
import app.tela.feature.ir.irKeyForRemoteKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IrControlMappingTest {
    private val supported = mapOf(
        RemoteKey.UP to IrKey.UP,
        RemoteKey.DOWN to IrKey.DOWN,
        RemoteKey.LEFT to IrKey.LEFT,
        RemoteKey.RIGHT to IrKey.RIGHT,
        RemoteKey.CENTER to IrKey.OK,
        RemoteKey.BACK to IrKey.BACK,
        RemoteKey.HOME to IrKey.HOME,
        RemoteKey.MENU to IrKey.MENU,
        RemoteKey.POWER to IrKey.POWER,
        RemoteKey.VOLUME_UP to IrKey.VOLUME_UP,
        RemoteKey.VOLUME_DOWN to IrKey.VOLUME_DOWN,
    )

    @Test fun `shared controls map to the corresponding eleven real IR commands`() {
        assertEquals(11, supported.size)
        assertEquals(IrKey.entries.toSet(), supported.values.toSet())
        supported.forEach { (remoteKey, irKey) ->
            assertEquals("Wrong IR command for remote key $remoteKey", irKey, irKeyForRemoteKey(remoteKey))
        }
    }

    @Test fun `mute is unsupported instead of falling back to power or volume`() {
        assertNull(irKeyForRemoteKey(RemoteKey.MUTE))
    }

    @Test fun `unrelated Android key codes never transmit a guessed IR command`() {
        // Includes Enter, media controls and vendor-adjacent values rather than
        // silently treating every non-directional key as OK or power.
        for (code in 0..300) {
            if (code !in supported) assertNull("Unexpected IR command for $code", irKeyForRemoteKey(code))
        }
    }

    @Test fun `negative and out of range commands are rejected`() {
        for (code in listOf(Int.MIN_VALUE, -1000, -1, 301, 65535, Int.MAX_VALUE)) {
            assertNull("Unexpected IR command for $code", irKeyForRemoteKey(code))
        }
    }
}
