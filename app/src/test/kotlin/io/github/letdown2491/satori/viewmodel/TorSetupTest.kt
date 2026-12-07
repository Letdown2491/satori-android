package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.relay.TorManager.State
import io.github.letdown2491.satori.viewmodel.TorSetup.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorSetupTest {
    @Test fun `a new phone is asked`() {
        assertTrue(TorSetup.needed(asked = false, hasAccounts = false, torEnabled = false, state = State.Off))
    }

    @Test fun `once answered, nobody is asked again`() {
        assertFalse(TorSetup.needed(asked = true, hasAccounts = false, torEnabled = false, state = State.Off))
        assertFalse(TorSetup.needed(asked = true, hasAccounts = false, torEnabled = true, state = State.On(9050)))
    }

    @Test fun `people with an account aren't interrupted, such as after an update or when adding one`() {
        assertFalse(TorSetup.needed(asked = false, hasAccounts = true, torEnabled = false, state = State.Off))
        assertFalse(TorSetup.needed(asked = false, hasAccounts = true, torEnabled = true, state = State.On(9050)))
    }

    @Test fun `sign-in waits whenever Tor is on but not ready`() {
        for (state in listOf(State.Off, State.Starting(40), State.Stopping, State.Error("timed out"))) {
            assertTrue(TorSetup.needed(asked = true, hasAccounts = true, torEnabled = true, state = state))
        }
    }

    @Test fun `with Tor off the screen asks`() {
        assertEquals(Screen.Ask, TorSetup.screen(torEnabled = false, state = State.Off))
        // Turning Tor off from a failed start goes back to asking, not straight on.
        assertEquals(Screen.Ask, TorSetup.screen(torEnabled = false, state = State.Error("failed")))
    }

    @Test fun `choosing Tor shows its progress until it's ready`() {
        assertEquals(Screen.Starting(0), TorSetup.screen(torEnabled = true, state = State.Off))
        assertEquals(Screen.Starting(55), TorSetup.screen(torEnabled = true, state = State.Starting(55)))
        assertEquals(Screen.Ready, TorSetup.screen(torEnabled = true, state = State.On(9050)))
    }

    @Test fun `a failed start waits for a choice, and trying again shows progress`() {
        assertEquals(Screen.Failed, TorSetup.screen(torEnabled = true, state = State.Error("timed out")))
        assertEquals(Screen.Starting(0), TorSetup.screen(torEnabled = true, state = State.Starting(0)))
    }

    @Test fun `after a restart with Tor on, setup waits for it`() {
        assertTrue(TorSetup.needed(asked = true, hasAccounts = false, torEnabled = true, state = State.Starting(10)))
        assertEquals(Screen.Starting(10), TorSetup.screen(torEnabled = true, state = State.Starting(10)))
    }
}
