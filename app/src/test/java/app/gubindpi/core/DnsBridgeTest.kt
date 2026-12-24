package app.gubindpi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DnsBridgeTest {
    private val transactionId = 0x4a21

    @Test
    fun `maps built in DNS presets to their DoH hostnames`() {
        assertEquals("cloudflare-dns.com", DnsBridge.dohHostnameForAddress("1.1.1.1"))
        assertEquals("dns.google", DnsBridge.dohHostnameForAddress("8.8.8.8"))
        assertEquals("dns.quad9.net", DnsBridge.dohHostnameForAddress("9.9.9.9"))
        assertEquals("common.dot.dns.yandex.net", DnsBridge.dohHostnameForAddress("77.88.8.8"))
        assertNull(DnsBridge.dohHostnameForAddress("192.0.2.1"))
    }

    @Test
    fun `parses a compressed A answer`() {
        assertEquals("93.184.216.34", DnsBridge.parseA(response(), transactionId))
    }

    @Test
    fun `rejects mismatched id error response and truncated data`() {
        assertNull(DnsBridge.parseA(response(), transactionId + 1))
        assertNull(DnsBridge.parseA(response(flags = 0x8183), transactionId))
        assertNull(DnsBridge.parseA(response().copyOf(18), transactionId))
    }

    @Test
    fun `rejects invalid compression pointer and non A question`() {
        val badPointer = response().also { it[29] = 0x7f }
        assertNull(DnsBridge.parseA(badPointer, transactionId))

        val nonAQuestion = response().also { it[25] = 0; it[26] = 28 }
        assertNull(DnsBridge.parseA(nonAQuestion, transactionId))
    }

    private fun response(flags: Int = 0x8180): ByteArray = byteArrayOf(
        (transactionId ushr 8).toByte(), transactionId.toByte(),
        (flags ushr 8).toByte(), flags.toByte(),
        0, 1, // QDCOUNT
        0, 1, // ANCOUNT
        0, 0, // NSCOUNT
        0, 0, // ARCOUNT
        7, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
        3, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0,
        0, 1, 0, 1, // QTYPE/QCLASS
        0xc0.toByte(), 12, // compressed name pointer to question
        0, 1, 0, 1, // TYPE A, CLASS IN
        0, 0, 0, 60, // TTL
        0, 4, // RDLENGTH
        93, 184.toByte(), 216.toByte(), 34,
    )
}
