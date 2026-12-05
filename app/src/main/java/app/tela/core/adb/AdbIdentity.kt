package app.tela.core.adb

import dadb.AdbKeyPair
import java.io.File

internal object AdbIdentity {
    @Synchronized
    fun load(directory: File): AdbKeyPair {
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create ADB identity directory" }
        val privateKey = File(directory, "adbkey")
        val publicKey = File(directory, "adbkey.pub")
        if (!privateKey.exists() && !publicKey.exists()) {
            AdbKeyPair.generate(privateKey, publicKey)
        }
        check(privateKey.isFile && publicKey.isFile && publicKey.length() > 0) {
            "ADB identity is incomplete; existing keys have been preserved"
        }
        return AdbKeyPair.read(privateKey, publicKey)
    }
}
