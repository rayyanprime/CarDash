package com.example.cardash

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState

/** Controls whatever media app is playing on this phone. Needs notification access. */
class MusicController(private val ctx: Context) {
    private val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val component = ComponentName(ctx, NotifService::class.java)
    private var controller: MediaController? = null
    private var listening = false

    private val cb = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
    }
    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { pick(it) }

    fun start() {
        stop()
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, component)
            listening = true
            pick(msm.getActiveSessions(component))
        } catch (e: SecurityException) {
            // Notification access not granted yet
        }
    }

    fun stop() {
        controller?.unregisterCallback(cb)
        controller = null
        if (listening) {
            try { msm.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) {}
            listening = false
        }
    }

    private fun pick(list: List<MediaController>?) {
        controller?.unregisterCallback(cb)
        controller = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list?.firstOrNull()
        controller?.registerCallback(cb)
        publish()
    }

    private fun publish() {
        val c = controller
        if (c == null) { DashState.nowPlaying.value = NowPlaying(); return }
        val m = c.metadata
        DashState.nowPlaying.value = NowPlaying(
            title = m?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Unknown",
            artist = m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "",
            playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        )
    }

    fun playPause() {
        val c = controller ?: return
        if (DashState.nowPlaying.value.playing) c.transportControls.pause() else c.transportControls.play()
    }
    fun next() { controller?.transportControls?.skipToNext() }
    fun previous() { controller?.transportControls?.skipToPrevious() }
}
