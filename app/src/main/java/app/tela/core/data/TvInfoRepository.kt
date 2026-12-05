package app.tela.core.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import app.tela.core.adb.TvBinding
import app.tela.core.adb.TvSession
import app.tela.core.data.MemoryCapacity
import app.tela.core.data.OutputDisplay
import app.tela.core.data.StorageCapacity
import app.tela.core.data.TvInfoParsers
import dadb.Dadb
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class TvInfoChangedException : Exception()

internal data class TvInformation(
    val generation: Long,
    val deviceId: String,
    val deviceName: String,
    val manufacturer: String? = null,
    val brand: String? = null,
    val model: String? = null,
    val androidVersion: String? = null,
    val apiLevel: Int? = null,
    val buildId: String? = null,
    val securityPatch: String? = null,
    val architecture: String? = null,
    val cpuCores: Int? = null,
    val soc: String? = null,
    val memory: MemoryCapacity = MemoryCapacity(null, null),
    val storage: StorageCapacity? = null,
    val output: OutputDisplay = OutputDisplay(null, null, null),
    val addresses: List<String> = emptyList(),
    val transport: String? = null,
    val failedQueries: Int = 0,
)

internal data class TvConnectionDiagnostics(
    val generation: Long?,
    val deviceId: String?,
    val permissionRequired: Boolean,
    val permissionGranted: Boolean,
    val connected: Boolean,
    val host: String?,
    val port: Int?,
    val tcpReachable: Boolean?,
    val adbEchoPassed: Boolean?,
    val echoRoundTripMs: Long?,
)

internal class TvInfoRepository(context: Context, private val session: TvSession) {
    private val context = context.applicationContext

    suspend fun refresh(): TvInformation {
        val binding = session.binding()
        return withContext(Dispatchers.IO) {
            verify(binding)
            var failures = 0
            val result = session.openBound(binding, readTimeoutMs = 4_000).use { connection ->
                suspend fun query(command: String): String? {
                    currentCoroutineContext().ensureActive()
                    verify(binding)
                    return try {
                        val reply = connection.shell(command)
                        if (reply.exitCode == 0) reply.output else { failures++; null }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failures++
                        null
                    }
                }
                suspend fun <T> parse(fallback: T, block: suspend () -> T): T = try { block() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { failures++; fallback }
                val props = parse(emptyMap()) { TvInfoParsers.properties(query(PROPERTIES).orEmpty()) }
                val memory = parse(MemoryCapacity(null, null)) { TvInfoParsers.memory(query("cat /proc/meminfo").orEmpty()) }
                val cores = parse<Int?>(null) { TvInfoParsers.cores(query("cat /sys/devices/system/cpu/present").orEmpty()) }
                val storage = parse<StorageCapacity?>(null) { TvInfoParsers.storage(query("toybox df -k /storage/emulated/0 2>/dev/null || df -k /storage/self/primary 2>/dev/null").orEmpty()) }
                val display = parse(OutputDisplay(null, null, null)) { TvInfoParsers.display(query("dumpsys display").orEmpty()) }
                val addresses = parse(emptyList()) { TvInfoParsers.ipv4(query("ip -o -4 addr show 2>/dev/null").orEmpty()) }
                val transport = parse<String?>(null) { TvInfoParsers.networkTransport(query("dumpsys connectivity").orEmpty()) }
                fun property(name: String) = TvInfoParsers.present(props[name])
                TvInformation(
                    generation = binding.generation,
                    deviceId = binding.device.id,
                    deviceName = binding.device.displayName,
                    manufacturer = property("ro.product.manufacturer"),
                    brand = property("ro.product.brand"),
                    model = property("ro.product.model"),
                    androidVersion = property("ro.build.version.release"),
                    apiLevel = property("ro.build.version.sdk")?.toIntOrNull()?.takeIf { it > 0 },
                    buildId = property("ro.build.display.id") ?: property("ro.build.id"),
                    securityPatch = property("ro.build.version.security_patch"),
                    architecture = property("ro.product.cpu.abilist") ?: property("ro.product.cpu.abi"),
                    cpuCores = cores,
                    soc = property("ro.soc.model"),
                    memory = memory,
                    storage = storage,
                    output = display,
                    addresses = addresses,
                    transport = transport,
                    failedQueries = failures,
                )
            }
            currentCoroutineContext().ensureActive()
            verify(binding)
            result
        }
    }

    suspend fun diagnose(): TvConnectionDiagnostics {
        val binding = runCatching { session.binding() }.getOrNull()
        val permissionRequired = Build.VERSION.SDK_INT >= 37
        val granted = !permissionRequired || ContextCompat.checkSelfPermission(context, "android.permission.ACCESS_LOCAL_NETWORK") == PackageManager.PERMISSION_GRANTED
        if (binding == null) {
            return TvConnectionDiagnostics(null, null, permissionRequired, granted, false, null, null, null, null, null)
        }
        return withContext(Dispatchers.IO) {
            verify(binding)
            var tcp: Boolean? = null
            var echo: Boolean? = null
            var elapsed: Long? = null
            if (granted) {
                if (isNumericAddress(binding.device.host)) {
                    tcp = try {
                        Socket().use { it.connect(InetSocketAddress(binding.device.host, binding.device.port), 2_000) }
                        true
                    } catch (_: Exception) { false }
                }
                currentCoroutineContext().ensureActive()
                verify(binding)
                try {
                    session.openBound(binding, readTimeoutMs = 4_000).use { connection ->
                        val warmup = connection.shell("echo tela-info-diagnostic")
                        check(warmup.exitCode == 0 && warmup.output.trim() == "tela-info-diagnostic")
                        val started = SystemClock.elapsedRealtime()
                        val reply = connection.shell("echo tela-info-diagnostic")
                        val duration = SystemClock.elapsedRealtime() - started
                        echo = reply.exitCode == 0 && reply.output.trim() == "tela-info-diagnostic"
                        if (echo == true) elapsed = duration
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) { echo = false }
            }
            currentCoroutineContext().ensureActive()
            verify(binding)
            TvConnectionDiagnostics(
                binding.generation, binding.device.id, permissionRequired, granted, true,
                binding.device.host, binding.device.port, tcp, echo, elapsed,
            )
        }
    }

    fun isCurrent(generation: Long, deviceId: String): Boolean =
        runCatching { session.binding() }.getOrNull()?.let { it.generation == generation && it.device.id == deviceId } == true

    private fun verify(binding: TvBinding) {
        if (!session.matches(binding)) throw TvInfoChangedException()
    }

    private fun isNumericAddress(host: String): Boolean {
        if (host.contains(':')) return host.matches(Regex("[0-9a-fA-F:]+"))
        val octets = host.split('.')
        return octets.size == 4 && octets.all { part ->
            part.isNotEmpty() && part.all { it in '0'..'9' } && part.toIntOrNull()?.let { it in 0..255 } == true
        }
    }

    companion object {
        private val PROPERTY_NAMES = listOf(
            "ro.product.manufacturer", "ro.product.brand", "ro.product.model", "ro.build.version.release",
            "ro.build.version.sdk", "ro.build.display.id", "ro.build.id", "ro.build.version.security_patch",
            "ro.product.cpu.abilist", "ro.product.cpu.abi", "ro.soc.model",
        )
        private val PROPERTIES = "for prop in ${PROPERTY_NAMES.joinToString(" ")}; do printf '[%s]: [%s]\\n' \"\$prop\" \"\$(getprop \"\$prop\")\"; done"
    }
}
