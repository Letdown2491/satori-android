package io.github.letdown2491.satori.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookalikeTest {
    /** A real airdrop bot from Nov 27 2026, with Greek, Cyrillic and Cherokee lookalikes. */
    private val spam = "⚡️ ReΑl-time Solana Airdrop: CheСk Υour wallet! " +
        "https://ai.solhub.cc/?ref=9m8y19 \n🔗 Verify Ꭹour wallet & get Free ᏚOL now!"

    @Test
    fun `flags the airdrop bot`() {
        assertTrue(Lookalike.mixedScriptWords(spam) >= 4)
        assertTrue(Lookalike.isLookalike(spam))
    }

    @Test
    fun `spares real multilingual text`() {
        for (ok in listOf(
            "Plain English with a café and naïve résumé, nothing odd here.",
            "Nostrクライアントを作りました。 Satori is great",
            "Привет мир, hello world, это нормально",
            "Γειά σου κόσμε and hello again",
            "Math: α + β = γ, and the µs timing looks fine.",
        )) {
            assertFalse(ok, Lookalike.isLookalike(ok))
        }
    }

    @Test
    fun `one mixed word is not enough`() {
        assertFalse(Lookalike.isLookalike("Check out my ΝEW post about relays"))
    }

    @Test
    fun `fold turns lookalikes into latin`() {
        assertEquals("claim your free sol", Lookalike.fold("ClaiᎷ yՕur frЕe SΟL"))
        assertEquals("sats", Lookalike.fold("ＳＡＴＳ"))
    }

    @Test
    fun `containsWord respects word boundaries`() {
        assertTrue(Lookalike.containsWord("free sol now", "sol"))
        assertTrue(Lookalike.containsWord("sol!", "sol"))
        assertFalse(Lookalike.containsWord("the solution", "sol"))
        assertTrue(Lookalike.containsWord("the solution, then sol", "sol"))
    }
}
