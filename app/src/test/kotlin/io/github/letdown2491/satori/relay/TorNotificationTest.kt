package io.github.letdown2491.satori.relay

import io.github.letdown2491.satori.relay.TorNotification.Status
import io.matthewnelson.kmp.tor.runtime.TorState
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Tor notification is posted only when its status changes (#43). */
class TorNotificationTest {
    @Test fun `each daemon state has one status`() {
        assertEquals(Status.Connecting(0), Status.of(TorState.Daemon.Starting))
        assertEquals(Status.Connecting(45), Status.of(TorState.Daemon.On(45)))
        assertEquals(Status.Connected, Status.of(TorState.Daemon.On(100)))
        assertEquals(Status.Stopping, Status.of(TorState.Daemon.Stopping))
    }

    @Test fun `staying connected isn't a new status`() {
        assertEquals(Status.of(TorState.Daemon.On(100)), Status.of(TorState.Daemon.On(100)))
    }
}
