package app.tela.core.data

import java.io.ByteArrayOutputStream
import java.io.InputStream

internal fun InputStream.readBounded(limit: Int): ByteArray {
    require(limit > 0)
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer, 0, minOf(buffer.size, limit - output.size() + 1))
        if (count < 0) break
        check(output.size() + count <= limit) { "Input exceeds size limit" }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
