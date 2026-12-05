package app.tela.core.adb

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetSocketAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class LanScanner(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    suspend fun scan(onFound: (String) -> Unit): List<String> = coroutineScope {
        val network = connectivity.allNetworks.firstOrNull { candidate ->
            val capabilities = connectivity.getNetworkCapabilities(candidate)
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        } ?: return@coroutineScope emptyList()
        val address = connectivity.getLinkProperties(network)?.linkAddresses?.firstOrNull {
            it.address is Inet4Address
        } ?: return@coroutineScope emptyList()
        val hosts = nearbyIpv4Hosts(address.address.address, address.prefixLength)
        val semaphore = Semaphore(24)
        hosts.map { host ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val open = runCatching {
                        network.socketFactory.createSocket().use { socket ->
                            socket.connect(InetSocketAddress(host, 5555), 350)
                        }
                    }.isSuccess
                    if (open) { onFound(host); host } else null
                }
            }
        }.awaitAll().filterNotNull()
    }
}

internal fun nearbyIpv4Hosts(bytes: ByteArray, networkPrefix: Int): List<String> {
    require(bytes.size == 4 && networkPrefix in 0..32)
    if (networkPrefix >= 31) return emptyList()
    val prefix = maxOf(networkPrefix, 24)
    val local = bytes.fold(0L) { value, byte -> (value shl 8) or (byte.toLong() and 255L) }
    val mask = (0xffffffffL shl (32 - prefix)) and 0xffffffffL
    val base = local and mask
    val count = 1 shl (32 - prefix)
    return (1 until count - 1).map { base + it }.filterNot { it == local }.map { value ->
        (3 downTo 0).joinToString(".") { shift -> ((value shr (shift * 8)) and 255L).toString() }
    }
}
