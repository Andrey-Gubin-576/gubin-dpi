package app.gubindpi.core

import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Small direct-IP DoH bridge for byedpi's synchronous IPv4 resolver. */
object DnsBridge {
    private const val TAG = "GubinDoH"
    private val cache = ConcurrentHashMap<String, Pair<Long, String>>()
    private val random = SecureRandom()

    @JvmStatic
    fun resolveIpv4(host: String): String? {
        val normalized = host.trimEnd('.').lowercase()
        if (normalized.isEmpty() || normalized.length > 253) return null
        cache[normalized]?.takeIf { it.first > System.currentTimeMillis() }?.let { return it.second }
        return try {
            val answer = queryCloudflare(normalized) ?: return null
            cache[normalized] = System.currentTimeMillis() + 300_000L to answer
            answer
        } catch (e: Exception) {
            Log.w(TAG, "DoH lookup failed for $normalized; native resolver will fall back", e)
            null
        }
    }

    private fun queryCloudflare(host: String): String? {
        val id = random.nextInt(65536)
        val query = dnsQuery(host, id)
        val raw = Socket()
        raw.connect(InetSocketAddress(InetAddress.getByName("1.1.1.1"), 443), 2500)
        raw.soTimeout = 3000
        val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
            .createSocket(raw, "cloudflare-dns.com", 443, true) as SSLSocket
        ssl.soTimeout = 3000
        ssl.sslParameters = ssl.sslParameters.apply {
            serverNames = listOf(SNIHostName("cloudflare-dns.com"))
            endpointIdentificationAlgorithm = "HTTPS"
        }
        ssl.startHandshake()
        val out = ssl.outputStream
        val head = "POST /dns-query HTTP/1.1\r\nHost: cloudflare-dns.com\r\nAccept: application/dns-message\r\nContent-Type: application/dns-message\r\nContent-Length: ${query.size}\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(StandardCharsets.US_ASCII)); out.write(query); out.flush()
        val input = ssl.inputStream
        val header = readHeaders(input) ?: run { ssl.close(); return null }
        val contentLength = Regex("(?im)^Content-Length:\\s*(\\d+)").find(header)?.groupValues?.get(1)?.toIntOrNull()
        val body = if (contentLength != null) readExact(input, contentLength) else input.readBytes()
        ssl.close()
        return parseA(body, id)
    }

    private fun dnsQuery(host: String, id: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(id shr 8); out.write(id); out.write(1); out.write(0)
        out.write(0); out.write(1); out.write(0); out.write(0); out.write(0); out.write(0); out.write(0); out.write(0)
        host.split('.').forEach { label ->
            val bytes = label.toByteArray(StandardCharsets.US_ASCII)
            require(bytes.isNotEmpty() && bytes.size <= 63)
            out.write(bytes.size); out.write(bytes)
        }
        out.write(0); out.write(0); out.write(1); out.write(0); out.write(1)
        return out.toByteArray()
    }

    private fun parseA(data: ByteArray, id: Int): String? {
        if (data.size < 12 || u16(data, 0) != id || data[2].toInt() and 0x80 == 0 || u16(data, 6) < 1) return null
        var p = 12
        val qd = u16(data, 4)
        repeat(qd) {
            while (p < data.size && data[p].toInt() != 0) {
                val len = data[p].toInt() and 0xff
                if (len and 0xc0 == 0xc0) { p += 2; return@repeat }
                p += 1 + len
            }
            p += 1
            if (p + 4 > data.size) return null
            p += 4
        }
        val an = u16(data, 6)
        repeat(an) {
            if (p >= data.size) return null
            if (data[p].toInt() and 0xc0 == 0xc0) p += 2 else {
                while (p < data.size && data[p].toInt() != 0) p += 1 + (data[p].toInt() and 0xff)
                p++
            }
            if (p + 10 > data.size) return null
            val type = u16(data, p); val klass = u16(data, p + 2); val len = u16(data, p + 8); p += 10
            if (p + len > data.size) return null
            if (type == 1 && klass == 1 && len == 4) return InetAddress.getByAddress(data.copyOfRange(p, p + 4)).hostAddress
            p += len
        }
        return null
    }

    private fun u16(b: ByteArray, p: Int) = ((b[p].toInt() and 255) shl 8) or (b[p + 1].toInt() and 255)
    private fun readHeaders(input: InputStream): String? {
        val bytes = ByteArrayOutputStream(); var matched = 0
        while (bytes.size() < 16384) {
            val c = input.read(); if (c < 0) return null; bytes.write(c)
            matched = when { matched == 0 && c == 13 -> 1; matched == 1 && c == 10 -> 2; matched == 2 && c == 13 -> 3; matched == 3 && c == 10 -> 4; c == 13 -> 1; else -> 0 }
            if (matched == 4) return bytes.toString("US-ASCII")
        }
        return null
    }
    private fun readExact(input: InputStream, size: Int): ByteArray {
        val result = ByteArray(size); var offset = 0
        while (offset < size) { val n = input.read(result, offset, size - offset); if (n < 0) return result.copyOf(offset); offset += n }
        return result
    }
}
