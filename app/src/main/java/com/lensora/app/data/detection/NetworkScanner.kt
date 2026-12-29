package com.lensora.app.data.detection

import android.content.Context
import com.lensora.app.core.common.PrivacyLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

data class NetworkHost(
    val ip: String,
    val openPorts: List<Int>,
    val httpTitle: String?,
    val httpServer: String?,
    val cameraKeywordsMatched: Boolean,
    val matchedKeywords: List<String>
)

data class NetworkScanResult(
    val localIp: String?,
    val subnet: String?,
    val hosts: List<NetworkHost>,
    val scannedHostCount: Int,
    val limitations: List<String>,
    val statusMessage: String
)

/**
 * Privacy-respecting local network discovery:
 *  - No traffic leaves the local subnet.
 *  - Uses plain TCP connect probes (no auth bypass, no ARP spoofing).
 *  - MAC addresses are generally unavailable on modern Android: documented.
 */
@Singleton
class NetworkScanner @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context
) {
    private val cameraKeywords = listOf(
        "ipcam", "ip cam", "hikvision", "dahua", "cctv", "webcam", "web cam",
        "dvr", "nvr", "netcam", "axis", "reolink", "foscam", "tp-link", "cloud cam",
        "camera", "cam-", "smartcam"
    )
    private val probePorts = listOf(80, 8080, 8000, 554, 8888)

    suspend fun scan(
        timeoutPerHostMs: Long = 3000L,
        maxHosts: Int = 60,
        progress: (Float) -> Unit = {}
    ): NetworkScanResult = withContext(Dispatchers.IO) {
        val (ip, prefix) = findLocalIpv4()
        val limitations = ArrayList<String>()
        if (ip == null) {
            return@withContext NetworkScanResult(
                localIp = null, subnet = null, hosts = emptyList(), scannedHostCount = 0,
                limitations = listOf("No active IPv4 network interface found."),
                statusMessage = "No network detected"
            )
        }
        val mask: Long = if (prefix >= 32) -1L else ((1L shl prefix) - 1) shl (32 - prefix)
        val netAddr = ipToLong(ip) and mask
        val hostCount = max(0L, (netAddr or mask.inv()).and(0xFFFFFFFFL) - netAddr - 1).coerceAtMost(maxHosts.toLong())
        if (hostCount <= 0) {
            return@withContext NetworkScanResult(
                localIp = ip, subnet = longToIp(netAddr) + "/$prefix", hosts = emptyList(),
                scannedHostCount = 0, limitations = limitations,
                statusMessage = "No reachable host range on this subnet"
            )
        }
        limitations.add(
            "MAC addresses and manufacturer names require ARP access which Android restricts; they are omitted."
        )
        limitations.add("Device identification relies only on reachable ports and HTTP banners on your own network.")

        val semaphore = Semaphore(24)
        val counter = AtomicInteger(0)
        val total = hostCount.toInt()

        val hosts = coroutineScope {
            (1..total).map { off ->
                async {
                    semaphore.withPermit {
                        val hostIp = longToIp(netAddr + off)
                        val n = counter.incrementAndGet()
                        progress(n.toFloat() / total)
                        probeHost(hostIp, timeoutPerHostMs)
                    }
                }
            }.awaitAll()
        }.filterNotNull()

        val reachable = hosts.count { it.openPorts.isNotEmpty() }
        val status = "Scanned $total hosts; $reachable reachable."
        NetworkScanResult(
            localIp = ip,
            subnet = longToIp(netAddr) + "/$prefix",
            hosts = hosts,
            scannedHostCount = total,
            limitations = limitations,
            statusMessage = status
        )
    }

    private fun findLocalIpv4(): Pair<String?, Int> {
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull()
            ?.toList() ?: return null to 0
        for (iface in interfaces) {
            if (!iface.isUp || iface.isLoopback) continue
            for (ia in iface.interfaceAddresses) {
                val a = ia.address
                if (a is Inet4Address && !a.isLoopbackAddress) {
                    return a.hostAddress to ia.networkPrefixLength.toInt()
                }
            }
        }
        return null to 0
    }

    private fun probeHost(ip: String, timeoutMs: Long): NetworkHost? {
        val open = probePorts.filter { port -> isPortOpen(ip, port, timeoutMs) }
        if (open.isEmpty()) return null
        var title: String? = null
        var server: String? = null
        val httpPort = listOf(80, 8000, 8080).firstOrNull { it in open }
        if (httpPort != null) {
            val (t, s) = fetchHttpBanner(ip, httpPort, timeoutMs)
            title = t
            server = s
        }
        val haystack = buildString {
            append(title ?: "").append(' ').append(server ?: "")
        }.lowercase()
        val matched = cameraKeywords.filter { haystack.contains(it) }
        val host = NetworkHost(
            ip = ip,
            openPorts = open,
            httpTitle = title,
            httpServer = server,
            cameraKeywordsMatched = matched.isNotEmpty(),
            matchedKeywords = matched
        )
        PrivacyLog.d("probe $ip open=$open camera=${matched.isNotEmpty()}")
        return host
    }

    private fun isPortOpen(ip: String, port: Int, timeoutMs: Long): Boolean {
        if (timeoutMs <= 0) return false
        return try {
            Socket().use { s ->
                s.connect(InetAddress.getByName(ip).let { java.net.InetSocketAddress(it, port) }, timeoutMs.toInt())
                true
            }
        } catch (t: Throwable) {
            false
        }
    }

    private fun fetchHttpBanner(ip: String, port: Int, timeoutMs: Long): Pair<String?, String?> = try {
        Socket().use { s ->
            s.connect(InetAddress.getByName(ip).let { java.net.InetSocketAddress(it, port) }, (timeoutMs.coerceAtMost(2500)).toInt())
            s.soTimeout = 1500
            s.getOutputStream().write(("GET / HTTP/1.0\r\nHost: $ip\r\n\r\n").toByteArray())
            s.getOutputStream().flush()
            val buffer = ByteArray(32768)
            val n = s.getInputStream().read(buffer)
            if (n <= 0) return@use null to null
            val text = String(buffer, 0, n)
            val title = Regex("(?i)<title[^>]*>([^<]*)</title>").find(text)?.groupValues?.getOrNull(1)?.trim()
            val server = Regex("(?i)^server: *(.+)$", RegexOption.MULTILINE).find(text)?.groupValues?.getOrNull(1)?.trim()
            title to server
        }
    } catch (t: Throwable) {
        null to null
    }

    private fun ipToLong(ip: String): Long {
        val parts = ip.split('.').map { it.toLong() }
        return (parts[0] shl 24) or (parts[1] shl 16) or (parts[2] shl 8) or parts[3]
    }

    private fun longToIp(v: Long): String {
        val i = v and 0xFFFFFFFFL
        return "${(i shr 24) and 0xFF}.${(i shr 16) and 0xFF}.${(i shr 8) and 0xFF}.${i and 0xFF}"
    }
}
