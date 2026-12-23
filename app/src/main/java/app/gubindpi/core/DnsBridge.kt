package app.gubindpi.core

import android.os.Build
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.IDN
import java.net.InetAddress
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Non-blocking direct-IP DNS bridge for byedpi's synchronous IPv4 resolver callback. */
object DnsBridge {
    private const val TAG = "GubinDoH"
    private const val DOH_HOST = "cloudflare-dns.com"
    private const val DOH_IP = "1.1.1.1"
    private const val MAX_DNS_MESSAGE_BYTES = 65_535
    private const val MAX_CACHE_ENTRIES = 1_024
    private const val NEGATIVE_CACHE_MS = 5_000L
    private const val RESOLVER_COOLDOWN_MS = 30_000L
    private const val CONNECT_TIMEOUT_MS = 700
    private const val READ_TIMEOUT_MS = 1_000
    private val cache = ConcurrentHashMap<String, Pair<Long, String>>()
    private val negativeCache = ConcurrentHashMap<String, Long>()
    private val resolverCooldown = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap<String, Boolean>()
    private val resolverExecutor = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(128),
        { runnable -> Thread(runnable, "gubin-dns-resolver").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy(),
    )
    private val random = SecureRandom()
    @Volatile private var configuredDnsServer: String? = DOH_IP

    /** Set from the active engine configuration before the native proxy starts. */
    @JvmStatic
    fun configure(dnsServer: String?) {
        val normalized = dnsServer?.trim()?.takeIf { it.isNotEmpty() }
        if (configuredDnsServer != normalized) {
            configuredDnsServer = normalized
            cache.clear()
            negativeCache.clear()
            resolverCooldown.clear()
            inFlight.clear()
        }
    }

    @JvmStatic
    fun resolveIpv4(host: String): String? {
        val normalized = try {
            IDN.toASCII(host.trimEnd('.'), IDN.USE_STD3_ASCII_RULES).lowercase()
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (normalized.isEmpty() || normalized.length > 253) return null
        val now = System.currentTimeMillis()
        cache[normalized]?.takeIf { it.first > now }?.let { return it.second }
        negativeCache[normalized]?.let { expires ->
            if (expires > now) return null
            negativeCache.remove(normalized, expires)
        }
        val resolver = configuredDnsServer ?: return null
        if ((resolverCooldown[resolver] ?: 0L) > now) {
            rememberFailure(normalized, now)
            return null
        }
        val requestKey = "$resolver\u0000$normalized"
        if (inFlight.putIfAbsent(requestKey, true) != null) return null
        try {
            resolverExecutor.execute {
                try {
                    val answer = if (resolver == DOH_IP) queryCloudflare(normalized)
                        else queryDnsServer(normalized, resolver)
                    if (configuredDnsServer == resolver) {
                        if (answer == null) rememberFailure(normalized, System.currentTimeMillis())
                        else {
                            negativeCache.remove(normalized)
                            rememberSuccess(normalized, answer)
                        }
                    }
                } catch (e: Exception) {
                    if (configuredDnsServer == resolver) {
                        resolverCooldown[resolver] = System.currentTimeMillis() + RESOLVER_COOLDOWN_MS
                        rememberFailure(normalized, System.currentTimeMillis())
                        Log.w(TAG, "DNS lookup via $resolver failed for $normalized; native resolver will fall back", e)
                    }
                } finally {
                    inFlight.remove(requestKey)
                }
            }
        } catch (_: RejectedExecutionException) {
            inFlight.remove(requestKey)
            rememberFailure(normalized, now)
        }
        // The callback is invoked synchronously by native code; return immediately on a cache miss.
        return null
    }

    private fun rememberSuccess(host: String, address: String) {
        val now = System.currentTimeMillis()
        if (cache.size >= MAX_CACHE_ENTRIES) {
            for ((key, entry) in cache) if (entry.first <= now) cache.remove(key, entry)
        }
        if (cache.size < MAX_CACHE_ENTRIES) cache[host] = now + 300_000L to address
    }

    private fun rememberFailure(host: String, now: Long) {
        if (negativeCache.size >= MAX_CACHE_ENTRIES) {
            for ((key, expires) in negativeCache) if (expires <= now) negativeCache.remove(key, expires)
        }
        if (negativeCache.size < MAX_CACHE_ENTRIES) {
            negativeCache[host] = now + NEGATIVE_CACHE_MS
        }
    }

    private fun queryDnsServer(host: String, server: String): String? {
        val address = when {
            server.contains(':') -> InetAddress.getByName(server)
            server.matches(Regex("[0-9]{1,3}(?:\\.[0-9]{1,3}){3}")) &&
                server.split('.').all { it.toInt() in 0..255 } -> InetAddress.getByName(server)
            else -> throw IllegalArgumentException("DNS server must be a numeric IP address")
        }
        val id = random.nextInt(65_536)
        val query = dnsQuery(host, id)
        val response = ByteArray(MAX_DNS_MESSAGE_BYTES)
        DatagramSocket().use { socket ->
            socket.soTimeout = READ_TIMEOUT_MS
            val target = InetSocketAddress(address, 53)
            socket.connect(target)
            socket.send(DatagramPacket(query, query.size))
            val packet = DatagramPacket(response, response.size)
            socket.receive(packet)
            return parseA(packet.data.copyOf(packet.length), id)
        }
    }

    private fun queryCloudflare(host: String): String? {
        val id = random.nextInt(65_536)
        val query = dnsQuery(host, id)
        val raw = Socket()
        try {
            raw.connect(InetSocketAddress(DOH_IP, 443), CONNECT_TIMEOUT_MS)
            raw.soTimeout = READ_TIMEOUT_MS
            val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(raw, DOH_HOST, 443, true) as SSLSocket
            try {
                ssl.soTimeout = READ_TIMEOUT_MS
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    ssl.sslParameters = ssl.sslParameters.apply {
                        serverNames = listOf(SNIHostName(DOH_HOST))
                        endpointIdentificationAlgorithm = "HTTPS"
                    }
                }
                ssl.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(DOH_HOST, ssl.session)) {
                    throw SSLPeerUnverifiedException("DoH TLS certificate does not match $DOH_HOST")
                }

                val head = "POST /dns-query HTTP/1.1\r\n" +
                    "Host: $DOH_HOST\r\n" +
                    "Accept: application/dns-message\r\n" +
                    "Content-Type: application/dns-message\r\n" +
                    "Content-Length: ${query.size}\r\n" +
                    "Connection: close\r\n\r\n"
                ssl.outputStream.apply {
                    write(head.toByteArray(StandardCharsets.US_ASCII))
                    write(query)
                    flush()
                }

                val input = ssl.inputStream
                val header = readHeaders(input) ?: throw IOException("DoH server closed before headers")
                val status = header.lineSequence().firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull()
                if (status != 200) throw IOException("DoH server returned HTTP $status")
                val contentLength = Regex("(?im)^Content-Length:\\s*(\\d+)")
                    .find(header)?.groupValues?.get(1)?.toIntOrNull()
                if (contentLength != null && contentLength !in 12..MAX_DNS_MESSAGE_BYTES) {
                    throw IOException("DoH response length is invalid")
                }
                val body = if (contentLength != null) readExact(input, contentLength)
                    else readBounded(input, MAX_DNS_MESSAGE_BYTES)
                if (contentLength != null && body.size != contentLength) {
                    throw IOException("DoH response ended early")
                }
                return parseA(body, id)
            } finally {
                ssl.close()
            }
        } finally {
            raw.close()
        }
    }

    private fun dnsQuery(host: String, id: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(id shr 8); out.write(id)
        out.write(1); out.write(0) // standard recursive query
        out.write(0); out.write(1) // one question
        out.write(0); out.write(0) // answer count
        out.write(0); out.write(0) // authority count
        out.write(0); out.write(0) // additional count
        var wireLength = 1
        host.split('.').forEach { label ->
            val bytes = label.toByteArray(StandardCharsets.US_ASCII)
            require(bytes.isNotEmpty() && bytes.size <= 63 && bytes.all { it.toInt() in 0x21..0x7e })
            wireLength += bytes.size + 1
            require(wireLength <= 255)
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0); out.write(0); out.write(1) // QTYPE A
        out.write(0); out.write(1) // QCLASS IN
        return out.toByteArray()
    }

    internal fun parseA(data: ByteArray, id: Int): String? {
        if (data.size < 12 || u16(data, 0) != id) return null
        val flags = u16(data, 2)
        if (flags and 0x8000 == 0 || flags and 0x7800 != 0 || flags and 0x0200 != 0 || flags and 0x000f != 0) return null
        val questions = u16(data, 4)
        if (questions != 1) return null
        var p = skipName(data, 12) ?: return null
        if (p + 4 > data.size || u16(data, p) != 1 || u16(data, p + 2) != 1) return null
        p += 4

        val answers = u16(data, 6)
        repeat(answers) {
            p = skipName(data, p) ?: return null
            if (p + 10 > data.size) return null
            val type = u16(data, p)
            val klass = u16(data, p + 2)
            val dataLength = u16(data, p + 8)
            p += 10
            if (p + dataLength > data.size) return null
            if (type == 1 && klass == 1 && dataLength == 4) {
                return InetAddress.getByAddress(data.copyOfRange(p, p + 4)).hostAddress
            }
            p += dataLength
        }
        return null
    }

    /** Returns the offset after an uncompressed DNS name or a compression pointer. */
    private fun skipName(data: ByteArray, start: Int): Int? {
        var p = start
        while (p < data.size) {
            val length = data[p].toInt() and 0xff
            if (length and 0xc0 == 0xc0) {
                if (p + 1 >= data.size) return null
                val target = ((length and 0x3f) shl 8) or (data[p + 1].toInt() and 0xff)
                return if (target < data.size) p + 2 else null
            }
            if (length and 0xc0 != 0) return null
            p++
            if (length == 0) return p
            if (p + length > data.size) return null
            p += length
        }
        return null
    }

    private fun u16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xff) shl 8) or (bytes[offset + 1].toInt() and 0xff)

    private fun readHeaders(input: InputStream): String? {
        val bytes = ByteArrayOutputStream()
        var matched = 0
        while (bytes.size() < 16_384) {
            val value = input.read()
            if (value < 0) return null
            bytes.write(value)
            matched = when {
                matched == 0 && value == 13 -> 1
                matched == 1 && value == 10 -> 2
                matched == 2 && value == 13 -> 3
                matched == 3 && value == 10 -> 4
                value == 13 -> 1
                else -> 0
            }
            if (matched == 4) return bytes.toString("US-ASCII")
        }
        return null
    }

    private fun readExact(input: InputStream, size: Int): ByteArray {
        val result = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val count = input.read(result, offset, size - offset)
            if (count < 0) break
            offset += count
        }
        return result.copyOf(offset)
    }

    private fun readBounded(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(maxBytes, 512))
        val buffer = ByteArray(4096)
        while (out.size() < maxBytes) {
            val count = input.read(buffer, 0, minOf(buffer.size, maxBytes - out.size()))
            if (count < 0) break
            if (count > 0) out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }
}
