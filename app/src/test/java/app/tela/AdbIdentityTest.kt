package app.tela

import app.tela.core.adb.AdbIdentity
import dadb.AdbKeyPair
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AdbIdentityTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun `loads nonempty null terminated public key for authorization`() {
        val directory = temporary.newFolder("identity")
        val identity = AdbIdentity.load(directory)
        val expected = File(directory, "adbkey.pub").readBytes() + byteArrayOf(0)
        val actual = publicPayload(identity)
        assertTrue(actual.size > 700)
        assertEquals(0.toByte(), actual.last())
        assertArrayEquals(expected, actual)
    }

    @Test
    fun `reload preserves both keys and authorization payload`() {
        val directory = temporary.newFolder("identity")
        val first = AdbIdentity.load(directory)
        val privateBytes = File(directory, "adbkey").readBytes()
        val publicBytes = File(directory, "adbkey.pub").readBytes()
        val second = AdbIdentity.load(directory)
        assertArrayEquals(privateBytes, File(directory, "adbkey").readBytes())
        assertArrayEquals(publicBytes, File(directory, "adbkey.pub").readBytes())
        assertArrayEquals(publicPayload(first), publicPayload(second))
    }

    @Test
    fun `incomplete identity fails without silently rotating private key`() {
        val directory = temporary.newFolder("identity")
        val privateKey = File(directory, "adbkey")
        val original = "preserve existing private key".toByteArray()
        privateKey.writeBytes(original)
        val result = runCatching { AdbIdentity.load(directory) }
        assertTrue(result.isFailure)
        assertArrayEquals(original, privateKey.readBytes())
    }

    private fun publicPayload(identity: AdbKeyPair): ByteArray {
        val getter = AdbKeyPair::class.java.methods.single {
            it.name.startsWith("getPublicKeyBytes") && it.parameterCount == 0
        }
        return getter.invoke(identity) as ByteArray
    }
}
