package com.deniscerri.ytdl.ui

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.IBinder
import android.os.PowerManager
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.preference.PreferenceManager
import com.deniscerri.ytdl.MainActivity
import com.deniscerri.ytdl.util.VideoPlayerUtil
import com.deniscerri.ytdl.util.keepAudioOnStop
import com.deniscerri.ytdl.util.resumePosition
import java.security.MessageDigest

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class DownloadPlayback : MediaSessionService(), Player.Listener {
    private val positions by lazy { getSharedPreferences("video_positions", Context.MODE_PRIVATE) }
    private val preferences by lazy { PreferenceManager.getDefaultSharedPreferences(this) }
    private var session: MediaSession? = null

    // The local UI shares the decoder directly so split video/audio MediaSources stay intact.
    inner class PlaybackBinder : Binder() {
        val playback get() = this@DownloadPlayback
    }

    override fun onBind(intent: Intent?): IBinder? {
        val mediaBinder = super.onBind(intent)
        return if (intent?.action == LOCAL_BIND) PlaybackBinder() else mediaBinder
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    private fun getOrCreatePlayer(): ExoPlayer {
        player?.let { return it }
        val current = VideoPlayerUtil.buildPlayer(applicationContext, backgroundPlayback = true)
        current.addListener(this)
        player = current
        val launch = Intent(this, MainActivity::class.java)
        val activity = PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, current).setSessionActivity(activity).build().also { addSession(it) }
        return current
    }

    fun hideVideo() {
        val keepAudio = keepAudioOnStop(
            preferences.getBoolean("screen_off_playback", true),
            getSystemService(PowerManager::class.java).isInteractive,
            getSystemService(KeyguardManager::class.java).isKeyguardLocked
        )
        if (!keepAudio) player?.pause()
        setVideoEnabled(false)
        save()
    }

    fun setVideoEnabled(enabled: Boolean) {
        val current = player ?: return
        current.trackSelectionParameters = current.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !enabled)
            .build()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying) save()
    }

    private var positionKey: String? = null
    var player: ExoPlayer? = null
        private set
    var path = ""
        private set
    var previewTitle: String? = null
        private set
    var expanded = false
    var right = true
    var bottom = true

    fun openPreview(source: MediaSource, title: String) {
        save()
        path = ""
        positionKey = null
        previewTitle = title
        val current = getOrCreatePlayer()
        current.setMediaSource(source)
        current.prepare()
        current.play()
    }

    fun open(uri: Uri, path: String): ExoPlayer {
        previewTitle = null
        val current = getOrCreatePlayer()
        if (this.path != path) {
            save()
            this.path = path
            positionKey = if (preferences.getBoolean("incognito", false)) null else {
                MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).joinToString("") { "%02x".format(it) }
            }
            val start = positionKey?.let { positions.getLong(it, 0L) } ?: 0L
            val title = uri.lastPathSegment.orEmpty().substringAfterLast('/')
            val media = MediaItem.Builder().setUri(uri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build()).build()
            current.setMediaItem(media, start)
        } else if (current.playbackState == Player.STATE_ENDED) {
            current.seekTo(0)
        }
        current.prepare()
        current.play()
        return current
    }

    fun save() {
        val key = positionKey ?: return
        val current = player ?: return
        if (preferences.getBoolean("incognito", false) || current.duration <= 0) return
        val position = if (current.playbackState == Player.STATE_ENDED) 0L
            else resumePosition(current.currentPosition, current.duration)
        val edit = positions.edit()
        if (position == 0L) edit.remove(key) else edit.putLong(key, position)
        edit.apply()
    }

    fun close() {
        releasePlayback()
        stopSelf()
    }

    private fun releasePlayback() {
        save()
        player?.removeListener(this)
        player?.stop()
        player?.clearMediaItems()
        session?.let {
            removeSession(it)
            it.release()
        }
        session = null
        player?.release()
        player = null
        previewTitle = null
        positionKey = null
        path = ""
        expanded = false
    }

    override fun onDestroy() {
        releasePlayback()
        super.onDestroy()
    }

    companion object {
        const val LOCAL_BIND = "com.deniscerri.ytdl.BIND_PLAYBACK"
    }
}
