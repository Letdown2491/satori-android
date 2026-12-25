package io.github.letdown2491.satori

import androidx.navigation.NavType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Opening Wallet from the menu crashed when its link held the word "null". */
class WalletRouteTest {

    private fun tabRead(scruple: Boolean?): Boolean? {
        val link = Routes.wallet(scruple)
        val pattern = Regex(Regex.escape(Routes.WALLET).replace("{tab}", "\\E([^/?]+)\\Q"))
        val match = pattern.matchEntire(link)
        assertTrue("$link doesn't match ${Routes.WALLET}", match != null)
        // The app's own argument type, which reads "null" as no value and then crashes.
        val value = NavType.StringType.parseValue(match!!.groupValues[1])
        assertNotNull("$link has no value for the tab", value)
        return Routes.walletTab(value)
    }

    @Test
    fun `the menu lets Wallet pick the tab`() = assertEquals(null, tabRead(null))

    @Test
    fun `the zap sheet opens the tab it came from`() {
        assertEquals(true, tabRead(true))
        assertEquals(false, tabRead(false))
    }
}
