package io.github.letdown2491.satori.ui.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class ScrupleTextTest {
    @Test
    fun `grains as XSL keep every digit that matters`() {
        assertEquals("0.0125", xsl(1_250_000, Locale.US))
        assertEquals("0.00000001", xsl(1, Locale.US))
        assertEquals("100", xsl(10_000_000_000, Locale.US))
        assertEquals("0,0125", xsl(1_250_000, Locale.GERMANY))
        assertEquals("0", xsl(0, Locale.US))
    }

    @Test
    fun `short amounts never round`() {
        assertEquals("21", shortAmount(21))
        assertEquals("10K", shortAmount(10_000))
        assertEquals("1M", shortAmount(1_000_000))
        assertEquals("1500K", shortAmount(1_500_000))
        assertEquals("%,d".format(10_001), shortAmount(10_001))
    }
}
