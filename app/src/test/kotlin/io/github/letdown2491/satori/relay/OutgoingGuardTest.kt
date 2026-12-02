package io.github.letdown2491.satori.relay

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutgoingGuardTest {
    private val account = "ab".repeat(32)
    private val anon = "cd".repeat(32)

    @After fun reset() = OutgoingGuard.unblock()

    @Test
    fun `allows everything when nothing is blocked`() {
        assertTrue(OutgoingGuard.allows("""["REQ","s",{"authors":["$account"]}]"""))
    }

    @Test
    fun `blocks requests and events that name the account`() {
        OutgoingGuard.block(account)
        assertFalse(OutgoingGuard.allows("""["REQ","dms",{"kinds":[1059],"#p":["$account"]}]"""))
        assertFalse(OutgoingGuard.allows("""["REQ","n",{"authors":["$account"]}]"""))
        assertFalse(OutgoingGuard.allows("""["EVENT",{"pubkey":"$account","kind":1}]"""))
        assertFalse(OutgoingGuard.allows("""["REQ","x",{"#p":["${account.uppercase()}"]}]"""))
    }

    @Test
    fun `allows the anonymous session's own messages`() {
        OutgoingGuard.block(account)
        assertTrue(OutgoingGuard.allows("""["REQ","dms",{"kinds":[1059],"#p":["$anon"]}]"""))
        assertTrue(OutgoingGuard.allows("""["CLOSE","dms"]"""))
    }

    @Test
    fun `allows the account again after the session ends`() {
        OutgoingGuard.block(account)
        OutgoingGuard.unblock()
        assertTrue(OutgoingGuard.allows("""["REQ","n",{"authors":["$account"]}]"""))
    }
}
