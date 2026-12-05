package app.tela.core.adb

import android.content.Context
import app.tela.core.model.TvDevice
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File

/** Platform I/O is separate from session transitions so recovery can be tested without an Activity. */
internal interface TvTransportFactory {
    fun control(device: TvDevice, authorizationTimeoutMs: Int): Dadb
    fun bound(device: TvDevice, readTimeoutMs: Int): Dadb
    fun readTimeout(connection: Dadb, timeoutMs: Int)
}

internal class AndroidTvTransportFactory(context: Context) : TvTransportFactory {
    private val identityDirectory = File(context.applicationContext.filesDir, "adb")
    private var identity: AdbKeyPair? = null

    @Synchronized
    private fun keys(): AdbKeyPair = identity ?: AdbIdentity.load(identityDirectory).also { identity = it }

    override fun control(device: TvDevice, authorizationTimeoutMs: Int): Dadb =
        AdbSocketClient.connect(device.host, device.port, keys(), authorizationTimeoutMs)

    override fun bound(device: TvDevice, readTimeoutMs: Int): Dadb = if (readTimeoutMs == 0) {
        AdbSocketClient.connect(device.host, device.port, keys())
    } else Dadb.create(device.host, device.port, keys(), 5_000, readTimeoutMs, true)

    override fun readTimeout(connection: Dadb, timeoutMs: Int) = AdbSocketClient.setReadTimeout(connection, timeoutMs)
}
