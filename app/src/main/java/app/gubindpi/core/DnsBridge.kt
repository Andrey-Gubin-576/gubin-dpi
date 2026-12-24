package app.gubindpi.core

import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.IDN
import java.net.InetAddress
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Resolves through the selected server before the native resolver may use system DNS. */
object DnsBridge {
    private const val TAG = "GubinDNS"
    private const val MAX_DNS_MESSAGE_BYTES = 65_535
    private const val MAX_CACHE_ENTRIES = 1_024
    private const val NEGATIVE_CACHE_MS = 5_000L
    private const val RESOLVER_COOLDOWN_MS = 30_000L
    private const val CONNECT_TIMEOUT_MS = 700L
    private const val READ_TIMEOUT_MS = 1_000L
    private const val CALL_TIMEOUT_MS = 1_800L
    private const val DNS_TYPE_A = 1
    private const val DNS_TYPE_AAAA = 28
    private val cache = ConcurrentHashMap<String, Pair<Long, String>>()
    private val negativeCache = ConcurrentHashMap<String, Long>()
    private val resolverCooldown = ConcurrentHashMap<String, Long>()
    private val random = SecureRandom()
    private val httpClients = mutableMapOf<String, OkHttpClient>()
    private val dohEndpoints = mapOf(
        "1.1.1.1" to DohEndpoint("1.1.1.1", "cloudflare-dns.com"),
        "8.8.8.8" to DohEndpoint("8.8.8.8", "dns.google"),
        "9.9.9.9" to DohEndpoint("9.9.9.9", "dns.quad9.net"),
        "77.88.8.8" to DohEndpoint("77.88.8.8", "common.dot.dns.yandex.net"),
    )
    private val randomDnsMediaType = "application/dns-message".toMediaType()
    @Volatile private var configuredDnsServer: String? = "1.1.1.1"

    private data class DohEndpoint(val address: String, val hostname: String)

    /** Set from the active engine configuration before the native proxy starts. */
    @JvmStatic
    fun configure(dnsServer: String?) {
        val normalized = dnsServer?.trim()?.takeIf { it.isNotEmpty() }
        if (configuredDnsServer != normalized) {
            configuredDnsServer = normalized
            cache.clear()
            negativeCache.clear()
            resolverCooldown.clear()
        }
    }

    /** True means a selected resolver must be used; failure must not leak to system DNS. */
    @JvmStatic
    fun hasConfiguredResolver(): Boolean = configuredDnsServer != null

    @JvmStatic
    fun resolveAddress(host: String, preferIpv6: Boolean): String? {
        val normalized = try {
            IDN.toASCII(host.trimEnd('.'), IDN.USE_STD3_ASCII_RULES).lowercase()
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (normalized.isEmpty() || normalized.length > 253) return null
        val cacheKey = "$normalized|${if (preferIpv6) "dual" else "ipv4"}"
        val now = System.currentTimeMillis()
        cache[cacheKey]?.takeIf { it.first > now }?.let { return it.second }
        negativeCache[cacheKey]?.let { expires ->
            if (expires > now) return null
            negativeCache.remove(cacheKey, expires)
        }
        val resolver = configuredDnsServer ?: return null
        if ((resolverCooldown[resolver] ?: 0L) > now) {
            rememberFailure(cacheKey, now)
            return null
        }

        // When IPv6 is enabled, ask the selected resolver for AAAA first, then A.
        // This supports IPv6-only names without falling back to system DNS.
        val recordTypes = if (preferIpv6) listOf(DNS_TYPE_AAAA, DNS_TYPE_A) else listOf(DNS_TYPE_A)
        val endpoint = dohEndpoints[resolver]
        var lastError: Exception? = null
        for (recordType in recordTypes) {
            try {
                val answer = if (endpoint != null) queryDoh(normalized, endpoint, recordType)
                    else queryDnsServer(normalized, resolver, recordType)
                if (configuredDnsServer != resolver) return null
                if (answer != null) {
                    negativeCache.remove(cacheKey)
                    rememberSuccess(cacheKey, answer)
                    return answer
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (configuredDnsServer != resolver) return null
        val failedAt = System.currentTimeMillis()
        rememberFailure(cacheKey, failedAt)
        if (lastError != null) {
            resolverCooldown[resolver] = failedAt + RESOLVER_COOLDOWN_MS
            Log.w(TAG, "DNS lookup via $resolver failed for $normalized", lastError)
        }
        return null
    }

    /** Compatibility wrapper for callers and tests that explicitly need an IPv4 result. */
    @JvmStatic
    fun resolveIpv4(host: String): String? = resolveAddress(host, preferIpv6 = false)

    internal fun dohHostnameForAddress(address: String): String? = dohEndpoints[address]?.hostname

    private fun clientFor(endpoint: DohEndpoint): OkHttpClient = synchronized(httpClients) {
        httpClients.getOrPut(endpoint.hostname) {
            val directAddress = InetAddress.getByName(endpoint.address)
            OkHttpClient.Builder()
                .dns(object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> =
                        if (hostname.equals(endpoint.hostname, ignoreCase = true)) listOf(directAddress)
                        else throw UnknownHostException("Unexpected DoH host: $hostname")
                })
                .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
                .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .writeTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .callTimeout(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .build()
        }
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

    private fun queryDnsServer(host: String, server: String, recordType: Int): String? {
        val address = when {
            server.contains(':') -> InetAddress.getByName(server)
            server.matches(Regex("[0-9]{1,3}(?:\\.[0-9]{1,3}){3}")) &&
                server.split('.').all { it.toInt() in 0..255 } -> InetAddress.getByName(server)
            else -> throw IllegalArgumentException("DNS server must be a numeric IP address")
        }
        val id = random.nextInt(65_536)
        val query = dnsQuery(host, id, recordType)
        val response = ByteArray(MAX_DNS_MESSAGE_BYTES)
        DatagramSocket().use { socket ->
            socket.soTimeout = READ_TIMEOUT_MS.toInt()
            val target = InetSocketAddress(address, 53)
            socket.connect(target)
            socket.send(DatagramPacket(query, query.size))
            val packet = DatagramPacket(response, response.size)
            socket.receive(packet)
            return parseAddress(packet.data.copyOf(packet.length), id, recordType)
        }
    }

    private fun queryDoh(host: String, endpoint: DohEndpoint, recordType: Int): String? {
        val id = random.nextInt(65_536)
        val request = Request.Builder()
            .url("https://${endpoint.hostname}/dns-query")
            .header("Accept", "application/dns-message")
            .post(dnsQuery(host, id, recordType).toRequestBody(randomDnsMediaType))
            .build()
        clientFor(endpoint).newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("DoH server returned HTTP ${response.code}")
            if (response.header("Content-Type")?.substringBefore(';')?.trim()
                    ?.equals("application/dns-message", ignoreCase = true) != true) {
                throw IOException("DoH server returned an unexpected content type")
            }
            val body = response.body ?: throw IOException("DoH server returned an empty response")
            if (body.contentLength() > MAX_DNS_MESSAGE_BYTES) throw IOException("DoH response is too large")
            val bytes = body.byteStream().use { readBounded(it, MAX_DNS_MESSAGE_BYTES) }
            if (bytes.size !in 12..MAX_DNS_MESSAGE_BYTES) throw IOException("DoH response length is invalid")
            return parseAddress(bytes, id, recordType)
        }
    }

    private fun readBounded(input: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(maxBytes, 512))
        val buffer = ByteArray(4_096)
        while (true) {
            val count = input.read(buffer, 0, minOf(buffer.size, maxBytes + 1 - output.size()))
            if (count < 0) break
            if (count == 0) continue
            output.write(buffer, 0, count)
            if (output.size() > maxBytes) throw IOException("DoH response is too large")
        }
        return output.toByteArray()
    }

    private fun dnsQuery(host: String, id: Int, recordType: Int): ByteArray {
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
        out.write(recordType shr 8); out.write(recordType) // QTYPE
        out.write(0); out.write(1) // QCLASS IN
        return out.toByteArray()
    }

    internal fun parseA(data: ByteArray, id: Int): String? =
        parseAddress(data, id, DNS_TYPE_A)

    internal fun parseAddress(data: ByteArray, id: Int, expectedType: Int): String? {
        if (expectedType != DNS_TYPE_A && expectedType != DNS_TYPE_AAAA) return null
        if (data.size < 12 || u16(data, 0) != id) return null
        val flags = u16(data, 2)
        if (flags and 0x8000 == 0 || flags and 0x7800 != 0 || flags and 0x0200 != 0 || flags and 0x000f != 0) return null
        val questions = u16(data, 4)
        if (questions != 1) return null
        var p = skipName(data, 12) ?: return null
        if (p + 4 > data.size || u16(data, p) != expectedType || u16(data, p + 2) != 1) return null
        p += 4

        val expectedLength = if (expectedType == DNS_TYPE_A) 4 else 16
        val answers = u16(data, 6)
        repeat(answers) {
            p = skipName(data, p) ?: return null
            if (p + 10 > data.size) return null
            val type = u16(data, p)
            val klass = u16(data, p + 2)
            val dataLength = u16(data, p + 8)
            p += 10
            if (p + dataLength > data.size) return null
            if (type == expectedType && klass == 1 && dataLength == expectedLength) {
                return InetAddress.getByAddress(data.copyOfRange(p, p + dataLength)).hostAddress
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

}
