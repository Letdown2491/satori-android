package io.github.letdown2491.satori.relay

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import io.github.letdown2491.satori.R
import io.matthewnelson.kmp.tor.common.api.ExperimentalKmpTorApi
import io.matthewnelson.kmp.tor.runtime.RuntimeEvent
import io.matthewnelson.kmp.tor.runtime.TorState
import io.matthewnelson.kmp.tor.runtime.core.OnEvent
import io.matthewnelson.kmp.tor.runtime.core.TorEvent
import io.matthewnelson.kmp.tor.runtime.service.AbstractTorServiceUI
import io.matthewnelson.kmp.tor.runtime.service.TorServiceUI

/**
 * The notification Android requires while Tor runs. It shows only Tor's state, so it is posted
 * only when that changes (#43). The library's own shows live traffic, which posted it about 35
 * times a minute in the background and held a wake lock each time.
 *
 * It has no actions: the in-app toggle is the single control point, so HttpClientFactory's proxy
 * state can't drift from the daemon's.
 */
@OptIn(ExperimentalKmpTorApi::class)
class TorNotification private constructor(args: Args) :
    TorServiceUI<TorNotification.Config, TorNotification.State>(args) {

    /** What the notification says. Two equal statuses look the same, so only a new one is posted. */
    sealed interface Status {
        data class Connecting(val percent: Int) : Status
        data object Connected : Status
        data object Stopping : Status

        companion object {
            fun of(daemon: TorState.Daemon): Status = when {
                daemon.isStopping -> Stopping
                daemon.isBootstrapped -> Connected
                else -> Connecting(daemon.bootstrap.toInt())
            }
        }
    }

    /** Nothing to configure, but the library needs at least one field. */
    class Config : AbstractTorServiceUI.Config(mapOf("style" to "status"))

    class State internal constructor(args: AbstractTorServiceUI.Args.Instance) :
        AbstractTorServiceUI.InstanceState<Config>(args) {

        @Volatile var status: Status = Status.Connecting(0)
            private set

        override val events: Set<TorEvent> = emptySet()
        override val observersTorEvent: Set<TorEvent.Observer> = emptySet()
        override val observersRuntimeEvent: Set<RuntimeEvent.Observer<*>> = setOf(
            RuntimeEvent.STATE.observer(null, OnEvent.Executor.Immediate) { state ->
                val next = Status.of(state.daemon)
                if (next != status) {
                    status = next
                    postStateChange()
                }
            }
        )
    }

    private val openApp: PendingIntent? =
        appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)?.let {
            PendingIntent.getActivity(appContext, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }

    private var posted: Status? = null

    override fun createProtected(args: AbstractTorServiceUI.Args.Instance): State = State(args)

    override fun onRender(displayed: State, hasPrevious: Boolean, hasNext: Boolean) {
        val status = displayed.status
        if (status == posted) return
        posted = status
        build(status).post()
    }

    private fun build(status: Status): Notification {
        val text = when (status) {
            is Status.Connecting -> appContext.getString(R.string.tor_status_connecting, status.percent)
            Status.Connected -> appContext.getString(R.string.tor_status_connected)
            Status.Stopping -> null
        }
        return NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(R.drawable.ic_onion)
            .setContentTitle(appContext.getString(R.string.tor_channel_name))
            .setContentText(text)
            .setContentIntent(openApp)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .build()
    }

    class Factory(info: NotificationInfo) :
        TorServiceUI.Factory<Config, State, TorNotification>(Config(), info) {

        override fun validate(context: Context) {
            context.getString(R.string.tor_status_connected)
        }

        override fun validateConfig(context: Context, config: Config) = Unit

        override fun createProtected(args: Args): TorNotification = TorNotification(args)
    }
}
