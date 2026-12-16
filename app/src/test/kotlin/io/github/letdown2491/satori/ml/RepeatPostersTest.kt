package io.github.letdown2491.satori.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatPostersTest {
    private val long = "ETH Reward Alert! Instant check for active Ethereum wallets. Verify here: https://example.cc/?ref=1"
    private val replyTo = listOf(listOf("e", "post"), listOf("p", "someone"))

    @Test
    fun `an account is hidden on its fifth repeat`() {
        val repeats = RepeatPosters()
        // The first copy is new; the next five are repeats.
        assertFalse(repeats.observe("0", "bot", long, replyTo))
        for (i in 1..4) assertFalse(repeats.observe("$i", "bot", long, replyTo))
        assertTrue(repeats.observe("5", "bot", long, replyTo))
        assertTrue(repeats.isHidden("bot"))
    }

    @Test
    fun `checking the same note again counts once`() {
        val repeats = RepeatPosters()
        repeat(10) { repeats.observe("same", "bot", long, replyTo) }
        assertFalse(repeats.isHidden("bot"))
    }

    @Test
    fun `short messages never count`() {
        val repeats = RepeatPosters()
        repeat(10) { assertFalse(repeats.observe("gm$it", "friend", "GM! Have a great day everyone", replyTo)) }
    }

    @Test
    fun `the same reply to different posts is not a repeat`() {
        val repeats = RepeatPosters()
        repeat(10) { repeats.observe("$it", "fan", long, listOf(listOf("e", "post$it"))) }
        assertFalse(repeats.isHidden("fan"))
        assertNotEquals(RepeatPosters.key(long, listOf(listOf("e", "a"))), RepeatPosters.key(long, listOf(listOf("e", "b"))))
    }

    @Test
    fun `hidden accounts come back after a restart`() {
        val first = RepeatPosters()
        for (i in 0..5) first.observe("$i", "bot", long, replyTo)
        val second = RepeatPosters().apply { restore(first.hidden()) }
        assertEquals(setOf("bot"), second.hidden())
        assertTrue(second.isHidden("bot"))
    }
}
