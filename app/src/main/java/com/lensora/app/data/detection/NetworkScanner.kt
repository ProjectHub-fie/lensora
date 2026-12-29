package com.lensora.app.data.detection

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.lensora.app.core.common.PrivacyLog
import com.lensora.app.domain.detection.ValidationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

/** Pure classification rules - unit-testable and free of Android APIs. */
object NetworkHeuristics {

    private val cameraKeywords = listOf(
        "hikvision", "dahua", "uniview", "vivotek", "mobotix", "hanwha", "techwin",
        "reolink", "foscam", "amcrest", "annke", "swann", "lorex", "tapo", "wyze",
        "axis", "onvif", "rtsp", "nvr", "dvr", "cctv", "ip camera", "ipcam",
        "network camera", "webcam", "cam-", "smartcam", "netcam", "goahead-webs",
        "boa/", "uc-httpd", "mini_httpd"
    )

    data class CameraIndicator(
        val isIndicator: Boolean,
        val strength: ValidationStatus,
        val confidence: Float?,
        val reasons: List<String>
    )

    fun matchedKeywords(title: String?, server: String?, rtspBanner: String?): List<String> {
        val haystack = buildString {
            append(title ?: "").append(' ')
            append(server ?: "").append(' ')
            append(rtspBanner ?: "")
        }.lowercase()
        return cameraKeywords.filter { haystack.contains(it) }
    }

    fun classify(
        openPorts: List<Int>,
        matchedKeywords: List<String>,
        rtspBanner: String?
    ): CameraIndicator {
        val reasons = ArrayList<String>()
        var strength = ValidationStatus.UNVERIFIED

        if (openPorts.contains(554) || openPorts.contains(8554)) {
            reasons.add("RTSP port open (${openPorts.filter { it == 554 || it == 8554 }.joinToString(", ")})")
            strength = ValidationStatus.WEAK
        }
        if (!rtspBanner.isNullOrBlank()) {
            reasons.add("RTSP server answered: ${rtspBanner.take(48)}")
            strength = ValidationStatus.MODERATE
        }
        if (matchedKeywords.isNotEmpty()) {
            reasons.add("banner matched ${matchedKeywords.joinToString(", ")}")
            strength = ValidationStatus.MODERATE
        }
        if (!rtspBanner.isNullOrBlank() && matchedKeywords.isNotEmpty()) {
            strength = ValidationStatus.STRONG
        }
        val isIndicator = strength != ValidationStatus.UNVERIFIED
        val confidence = when (strength) {
            ValidationStatus.STRONG -> 0.8f
            ValidationStatus.MODERATE -> 0.65f
            ValidationStatus.WEAK -> 0.4f
            ValidationStatus.UNVERIFIED -> null
        }
        if (!isIndicator) {
            reasons.add("no camera-specific banner or streaming port")
        }
        return CameraIndicator(isIndicator, strength, confidence, reasons)
    }
}

data class NetworkHost(
    val ip: String,
    val openPorts: List<Int>,
    val httpTitle: String?,
    val httpServer: String?,
    val rtspBanner: String?,
    val mac: String?,
    val manufacturer: String?,
    val matchedKeywords: List<String>,
    val indicator: NetworkHeuristics.CameraIndicator
)

data class NetworkScanResult(
    val localIp: String?,
    val subnet: String?,
    val hosts: List<NetworkHost>,
    val scannedHostCount: Int,
    val reachableHostCount: Int,
    val limitations: List<String>,
    val statusMessage: String
)

/**
 * Local-network discovery using only permitted Android APIs:
 *  - the active Wi-Fi/Ethernet interface is read from ConnectivityManager,
 *  - TCP connect probes stay inside the local subnet,
 *  - HTTP/RTSP banners are read and matched by [NetworkHeuristics],
 *  - MAC addresses are attempted from /proc/net/arp (usually blocked) and never
 *    invented; manufacturers are resolved from a small real OUI prefix table.
 *
 * No authentication is attempted, no device is accessed beyond a plain TCP
 * connect and a banner read, and unknown devices are explicitly not cameras.
 */
@Singleton
class NetworkScanner @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context
) {
    private val probePorts = listOf(80, 443, 554, 8000, 8080, 8443, 8554, 8899)

    suspend fun scan(
        timeoutPerHostMs: Long = 1200L,
        maxHosts: Int = 254,
        progress: (Float) -> Unit = {}
    ): NetworkScanResult = withContext(Dispatchers.IO) {
        val limitations = ArrayList<String>()
        val network = activeLocalIpv4()
        if (network == null) {
            return@withContext NetworkScanResult(
                localIp = null,
                subnet = null,
                hosts = emptyList(),
                scannedHostCount = 0,
                reachableHostCount = 0,
                limitations = listOf(
                    "No Wi-Fi or Ethernet network is connected. Mobile data does not expose a " +
                        "scannable local subnet."
                ),
                statusMessage = "No local network available."
            )
        }
        val (ip, prefix) = network
        val effectivePrefix = max(prefix, 24)
        val mask: Long = if (effectivePrefix >= 32) -1L else ((1L shl effectivePrefix) - 1) shl (32 - effectivePrefix)
        val netAddr = ipToLong(ip) and mask
        val hostCount = max(0L, (netAddr or mask.inv()).and(0xFFFFFFFFL) - netAddr - 1)
        if (hostCount <= 0) {
            return@withContext NetworkScanResult(
                localIp = ip,
                subnet = longToIp(netAddr) + "/$effectivePrefix",
                hosts = emptyList(),
                scannedHostCount = 0,
                reachableHostCount = 0,
                limitations = limitations,
                statusMessage = "No scannable host range on this interface."
            )
        }
        val total = hostCount.coerceAtMost(maxHosts.toLong()).toInt()
        if (hostCount > total) {
            limitations.add("Only the first $total hosts of ${longToIp(netAddr)}/$effectivePrefix were scanned.")
        }
        limitations.add(
            "MAC addresses require ARP table access, which modern Android blocks; " +
                "they are shown only when the system exposes them."
        )
        limitations.add(
            "A reachable device is not a camera. Only streaming ports and banner/RTSP keywords " +
                "are treated as indicators."
        )

        val arpTable = readArpTable()
        if (arpTable.isEmpty()) {
            limitations.add("ARP/MAC lookup unavailable on this Android version.")
        }

        val semaphore = Semaphore(16)
        val counter = AtomicInteger(0)
        val hosts = coroutineScope {
            (1..total).map { offset ->
                async {
                    semaphore.withPermit {
                        val hostIp = longToIp(netAddr + offset)
                        counter.incrementAndGet()
                        progress(counter.get().toFloat() / total)
                        probeHost(hostIp, timeoutPerHostMs, arpTable[hostIp])
                    }
                }
            }.awaitAll()
        }.filterNotNull()

        NetworkScanResult(
            localIp = ip,
            subnet = longToIp(netAddr) + "/$effectivePrefix",
            hosts = hosts.sortedBy { ipToLong(it.ip) },
            scannedHostCount = total,
            reachableHostCount = hosts.size,
            limitations = limitations,
            statusMessage = "Scanned $total local hosts; ${hosts.size} reachable, " +
                "${hosts.count { it.indicator.isIndicator }} with camera indicators."
        )
    }

    /** Active Wi-Fi/Ethernet IPv4 address and prefix length, or null. */
    private fun activeLocalIpv4(): Pair<String, Int>? {
        val activeInterface = activeInterfaceName()
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull()
            ?.toList() ?: return null
        val candidates = interfaces.filter { iface ->
            iface.isUp && !iface.isLoopback &&
                (activeInterface == null || iface.name == activeInterface) &&
                !iface.name.startsWith("rmnet") && !iface.name.startsWith("tun") &&
                !iface.name.startsWith("dummy")
        }
        for (iface in candidates.ifEmpty { interfaces }) {
            if (!iface.isUp || iface.isLoopback) continue
            if (iface.name.startsWith("rmnet") || iface.name.startsWith("tun")) continue
            for (address in iface.interfaceAddresses) {
                val value = address.address
                if (value is Inet4Address && !value.isLoopbackAddress) {
                    val prefix = address.networkPrefixLength.toInt().let { if (it <= 0) 24 else it }
                    return value.hostAddress to prefix
                }
            }
        }
        return null
    }

    private fun activeInterfaceName(): String? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val active = manager.activeNetwork ?: return null
        val capabilities = manager.getNetworkCapabilities(active) ?: return null
        val local = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        if (!local) return null
        return runCatching { manager.getLinkProperties(active)?.interfaceName }.getOrNull()
    }

    private suspend fun probeHost(ip: String, timeoutMs: Long, mac: String?): NetworkHost? {
        val perPortTimeout = timeoutMs.coerceIn(250L, 2500L)
        val open = coroutineScope {
            probePorts.map { port ->
                async { if (isPortOpen(ip, port, perPortTimeout)) port else null }
            }.awaitAll()
        }.filterNotNull()
        if (open.isEmpty()) return null

        val httpPort = open.firstOrNull { it == 80 || it == 8080 || it == 8000 }
        var title: String? = null
        var server: String? = null
        if (httpPort != null) {
            val banner = readHttpBanner(ip, httpPort, perPortTimeout)
            title = banner.first
            server = banner.second
        }
        val rtspPort = open.firstOrNull { it == 554 || it == 8554 }
        val rtspBanner = rtspPort?.let { readRtspBanner(ip, it, perPortTimeout) }
        val keywords = NetworkHeuristics.matchedKeywords(title, server, rtspBanner)
        val indicator = NetworkHeuristics.classify(open, keywords, rtspBanner)
        val manufacturer = mac?.let { OuiLookup.manufacturer(it) }
        PrivacyLog.d("probe $ip open=$open indicator=${indicator.strength.name}")
        return NetworkHost(
            ip = ip,
            openPorts = open,
            httpTitle = title,
            httpServer = server,
            rtspBanner = rtspBanner,
            mac = mac,
            manufacturer = manufacturer,
            matchedKeywords = keywords,
            indicator = indicator
        )
    }

    private fun isPortOpen(ip: String, port: Int, timeoutMs: Long): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(InetAddress.getByName(ip), port), timeoutMs.toInt())
            true
        }
    } catch (t: Throwable) {
        false
    }

    private fun readHttpBanner(ip: String, port: Int, timeoutMs: Long): Pair<String?, String?> = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(InetAddress.getByName(ip), port), timeoutMs.toInt())
            socket.soTimeout = timeoutMs.coerceAtMost(1200L).toInt()
            socket.getOutputStream().write(
                "GET / HTTP/1.0\r\nHost: $ip\r\nUser-Agent: LENSORA\r\nConnection: close\r\n\r\n".toByteArray()
            )
            socket.getOutputStream().flush()
            val text = readLimited(socket, 4096)
            val title = Regex("(?i)<title[^>]*>([^<]*)</title>").find(text)
                ?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
            val server = Regex("(?i)^server: *(.+)$", RegexOption.MULTILINE).find(text)
                ?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
            title to server
        }
    } catch (t: Throwable) {
        null to null
    }

    private fun readRtspBanner(ip: String, port: Int, timeoutMs: Long): String? = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(InetAddress.getByName(ip), port), timeoutMs.toInt())
            socket.soTimeout = timeoutMs.coerceAtMost(1200L).toInt()
            socket.getOutputStream().write(
                "OPTIONS rtsp://$ip:$port/ RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: LENSORA\r\n\r\n".toByteArray()
            )
            socket.getOutputStream().flush()
            val text = readLimited(socket, 512)
            text.takeIf { it.startsWith("RTSP/", ignoreCase = true) }?.lines()?.firstOrNull()?.trim()
        }
    } catch (t: Throwable) {
        null
    }

    private fun readLimited(socket: Socket, limit: Int): String {
        val buffer = ByteArray(limit)
        val input = socket.getInputStream()
        var read = 0
        while (read < limit) {
            val n = input.read(buffer, read, limit - read)
            if (n <= 0) break
            read += n
        }
        return String(buffer, 0, read)
    }

    /** Best-effort ARP table read. Returns an empty map when Android blocks it. */
    private fun readArpTable(): Map<String, String> {
        return try {
            val file = File("/proc/net/arp")
            if (!file.canRead()) return emptyMap()
            val lines = file.readLines()
            if (lines.size <= 1) return emptyMap()
            lines.drop(1).mapNotNull { line ->
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size >= 4 && parts[3].matches(Regex("([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}"))) {
                    parts[0] to parts[3].lowercase()
                } else {
                    null
                }
            }.toMap()
        } catch (t: Throwable) {
            PrivacyLog.w("ARP table unavailable")
            emptyMap()
        }
    }

    private fun ipToLong(ip: String): Long {
        val parts = ip.split('.').mapNotNull { it.toLongOrNull() }
        if (parts.size != 4) return 0L
        return (parts[0] shl 24) or (parts[1] shl 16) or (parts[2] shl 8) or parts[3]
    }

    private fun longToIp(value: Long): String {
        val v = value and 0xFFFFFFFFL
        return "${(v shr 24) and 0xFF}.${(v shr 16) and 0xFF}.${(v shr 8) and 0xFF}.${v and 0xFF}"
    }
}

/** Small, real IEEE OUI prefix table for the vendor names we can verify. */
object OuiLookup {
    private val prefixes = mapOf(
        "44:19:b6" to "Hikvision", "4c:bd:8f" to "Hikvision", "18:68:cb" to "Hikvision",
        "bc:ad:28" to "Hikvision", "3c:ef:8c" to "Dahua", "90:02:a9" to "Dahua",
        "4c:11:bf" to "Dahua", "38:af:29" to "Dahua", "00:40:8c" to "Axis",
        "ac:cc:8e" to "Axis", "50:c7:bf" to "TP-Link", "a4:2b:b0" to "TP-Link",
        "98:da:c4" to "TP-Link", "ec:71:db" to "Reolink", "00:62:6e" to "Foscam",
        "24:0a:c4" to "Espressif", "84:f3:eb" to "Espressif", "3c:61:05" to "Espressif",
        "00:e0:4c" to "Realtek", "f4:f5:d8" to "Google", "54:60:09" to "Google",
        "44:65:0d" to "Amazon", "68:54:fd" to "Amazon", "3c:22:fb" to "Apple",
        "f0:18:98" to "Apple", "8c:77:12" to "Samsung", "78:1c:5a" to "Samsung",
        "3c:97:0e" to "Intel", "00:1a:a1" to "Cisco", "00:1b:24" to "Hon Hai",
        "64:cc:2e" to "Xiaomi", "78:11:dc" to "Xiaomi", "48:a6:b8" to "Sonos"
    )

    fun manufacturer(mac: String): String? =
        prefixes[mac.lowercase().take(8)]
}
