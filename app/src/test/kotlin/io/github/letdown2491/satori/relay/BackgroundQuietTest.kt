package io.github.letdown2491.satori.relay

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** In the background, relays keep only DMs, notifications and group chats (#43). */
class BackgroundQuietTest {
    // `.invalid` never resolves, so no test reaches a real relay.
    private val url = "wss://relay.invalid"
    private val pool = RelayPool().apply { updateRelays(listOf(RelayConfig(url, read = true, write = true))) }

    @After fun close() = pool.disconnectAll()

    private fun req(subId: String) = """["REQ","$subId",{"kinds":[1]}]"""

    @Test fun `only DMs, notifications and groups stay subscribed`() {
        for (id in listOf("dms", "notif", "grp-abc", "feed", "thread-1", "engage-2")) pool.sendToRelay(url, req(id))
        assertEquals(6, pool.subscriptionTracker.getCount(url))

        pool.quietForBackground()

        assertEquals(3, pool.subscriptionTracker.getCount(url))
        assertEquals(listOf(url), pool.getRelayUrls())
    }

    @Test fun `an edit under way and the account's own lists still finish`() {
        for (id in listOf("query-1a2b", "self-data", "feed")) pool.sendToRelay(url, req(id))

        pool.quietForBackground()

        assertEquals(2, pool.subscriptionTracker.getCount(url))
    }

    @Test fun `idle temporary relays are closed`() {
        pool.preConnectEphemeral("wss://other.invalid")
        assertEquals(1, pool.getEphemeralCount())

        pool.quietForBackground(now = System.currentTimeMillis() + RelayPool.EPHEMERAL_MIN_IDLE_MS)

        assertEquals(0, pool.getEphemeralCount())
        assertEquals(false, pool.isOpen("wss://other.invalid"))
    }

    @Test fun `a temporary relay just used stays, for a reply still on its way`() {
        pool.preConnectEphemeral("wss://other.invalid")

        pool.quietForBackground()

        assertEquals(1, pool.getEphemeralCount())
        assertEquals(true, pool.isOpen("wss://other.invalid"))
    }
}
