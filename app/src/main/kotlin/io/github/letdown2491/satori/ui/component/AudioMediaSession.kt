package io.github.letdown2491.satori.ui.component

import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import io.github.letdown2491.satori.relay.HttpClientFactory

object AudioMediaSession {
    internal var session: MediaSession? = null
        private set
    private var appContext: Context? = null

    @OptIn(UnstableApi::class)
    fun attach(context: Context, player: Player) {
        if (session?.player === player) return
        val ctx = context.applicationContext
        release()
        appContext = ctx
        session = MediaSession.Builder(ctx, player).setId("satori-audio")
            .setBitmapLoader(HttpClientFactory.createSessionBitmapLoader(ctx))
            .build()
        ctx.startService(Intent(ctx, SatoriPlaybackService::class.java))
    }

    fun release() {
        session?.release()
        session = null
        appContext?.let {
            // Only stop the service if video isn't also holding it.
            if (VideoMediaSession.session == null) {
                it.stopService(Intent(it, SatoriPlaybackService::class.java))
            }
        }
        appContext = null
    }
}
