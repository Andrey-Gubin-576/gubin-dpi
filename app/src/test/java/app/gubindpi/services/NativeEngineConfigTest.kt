package app.gubindpi.services

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class NativeEngineConfigTest {
    @Test
    fun `ipv6 preference disables ipv6 when turned off`() {
        assertArrayEquals(
            arrayOf("ciadpi", "-Kt,h", "--no-ipv6"),
            NativeEngine.applyIpv6Preference(arrayOf("ciadpi", "-Kt,h"), enabled = false),
        )
    }

    @Test
    fun `ipv6 preference removes disable flags but preserves option values`() {
        assertArrayEquals(
            arrayOf("ciadpi", "-N", "-n", "-X", "--comment=--no-ipv6"),
            NativeEngine.applyIpv6Preference(
                arrayOf("ciadpi", "-NX", "-n", "-X", "--no-ipv6", "--comment=--no-ipv6"),
                enabled = true,
            ),
        )
    }
}
