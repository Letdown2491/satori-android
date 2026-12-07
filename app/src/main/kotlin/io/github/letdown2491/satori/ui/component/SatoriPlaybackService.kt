package io.github.letdown2491.satori.ui.component

import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class SatoriPlaybackService : MediaSessionService() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        VideoMediaSession.session?.let { addSession(it) }
        AudioMediaSession.session?.let { addSession(it) }
        return START_NOT_STICKY
    }

    @OptIn(UnstableApi::class)
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        // The service is exported so the system's media controls can reach it, but any app could
        // bind to it. Only Satori itself and trusted controllers get the session: the system, and
        // apps the user allowed to control media, such as notification listeners.
        if (controllerInfo.packageName != packageName && !controllerInfo.isTrusted) return null
        // Prefer audio when both exist (more likely to be the backgrounded stream).
        return AudioMediaSession.session ?: VideoMediaSession.session
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val audio = AudioMediaSession.session
        val video = VideoMediaSession.session
        val audioActive = audio != null && audio.player.playWhenReady
        val videoActive = video != null && video.player.playWhenReady
        if (!audioActive && !videoActive) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        VideoMediaSession.session?.let { removeSession(it) }
        AudioMediaSession.session?.let { removeSession(it) }
        super.onDestroy()
    }
}
