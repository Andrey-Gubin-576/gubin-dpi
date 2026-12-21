package app.gubindpi.utility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteCheckUtilsTest {
    @Test
    fun `unknown length accepts clean eof and rejects prefix limit`() {
        assertTrue(SiteCheckUtils.isResponseBodyComplete(-1L, 0L, readFailed = false))
        assertTrue(SiteCheckUtils.isResponseBodyComplete(-1L, 1024L, readFailed = false))
        assertFalse(SiteCheckUtils.isResponseBodyComplete(-1L, 0L, readFailed = true))
        assertFalse(SiteCheckUtils.isResponseBodyComplete(-1L, 1024L, readFailed = true))
        assertFalse(SiteCheckUtils.isResponseBodyComplete(-1L, 1024L * 1024L, readFailed = false))
    }

    @Test
    fun `known short length must be fully read`() {
        assertTrue(SiteCheckUtils.isResponseBodyComplete(10L, 10L, readFailed = false))
        assertFalse(SiteCheckUtils.isResponseBodyComplete(10L, 9L, readFailed = false))
        assertFalse(SiteCheckUtils.isResponseBodyComplete(10L, 10L, readFailed = true))
    }

    @Test
    fun `large content length needs evidence beyond bounded prefix`() {
        val prefix = 1024L * 1024L
        assertTrue(SiteCheckUtils.isResponseBodyComplete(prefix + 1, prefix + 1, readFailed = false))
        assertFalse(SiteCheckUtils.isResponseBodyComplete(prefix + 1, prefix, readFailed = false))
        assertFalse(SiteCheckUtils.isResponseBodyComplete(prefix + 1, prefix + 1, readFailed = true))
    }

    @Test
    fun `large content read budget has exactly one sentinel byte`() {
        assertEquals(1024 * 1024 + 1L, SiteCheckUtils.responseReadLimit(2L * 1024 * 1024))
        assertEquals(512L, SiteCheckUtils.responseReadLimit(512L))
        assertEquals(1024 * 1024L, SiteCheckUtils.responseReadLimit(-1L))
    }
}
