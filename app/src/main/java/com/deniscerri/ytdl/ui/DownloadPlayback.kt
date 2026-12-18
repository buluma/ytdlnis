package com.deniscerri.ytdl.ui

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.preference.PreferenceManager
import com.deniscerri.ytdl.MainActivity
import com.deniscerri.ytdl.util.VideoPlayerUtil
import com.deniscerri.ytdl.util.keepAudioOnStop
import com.deniscerri.ytdl.util.PlaybackQueue
import com.deniscerri.ytdl.util.PlaybackStore
import com.deniscerri.ytdl.util.WatchProgress
import com.deniscerri.ytdl.util.playbackMime
import com.deniscerri.ytdl.util.playbackTitle
import com.deniscerri.ytdl.util.playbackUri

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class DownloadPlayback : MediaSessionService(), Player.Listener {
    internal val store by lazy { PlaybackStore(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val checkpoint = object : Runnable {
        override fun run() {
            if (player?.isPlaying != true) return
            save()
            handler.postDelayed(this, 15000)
        }
    }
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
        handler.removeCallbacks(checkpoint)
        if (isPlaying) handler.postDelayed(checkpoint, 15000) else save()
    }

    private var privatePlayback = false
    private var switching = false
    private var dismissed = false
    private var video = false
    private var duration = 0L
    internal var playingQueue = false
        private set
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
        playingQueue = false
        previewTitle = title
        val current = getOrCreatePlayer()
        current.repeatMode = Player.REPEAT_MODE_OFF
        current.setMediaSource(source)
        current.prepare()
        current.play()
    }

    private fun media(path: String) = MediaItem.Builder()
        .setMediaId(path).setUri(playbackUri(path))
        .setMediaMetadata(MediaMetadata.Builder().setTitle(playbackTitle(path)).build()).build()

    internal val activePath get() = path.takeUnless { it.isEmpty() || privatePlayback || store.incognito }

    fun open(path: String) {
        val current = getOrCreatePlayer()
        val queue = if (store.incognito) PlaybackQueue() else store.queue
        val queued = path in queue.paths
        if (this.path != path || privatePlayback != store.incognito || playingQueue != queued) {
            save()
            switching = true
            try {
                previewTitle = null
                privatePlayback = store.incognito
                playingQueue = queued
                current.repeatMode = if (queued) queue.repeat else Player.REPEAT_MODE_OFF
                val paths = if (queued) queue.paths else listOf(path)
                current.setMediaItems(paths.map(::media), paths.indexOf(path), store.start(path))
                select(path)
            } finally {
                switching = false
            }
        } else if (current.playbackState == Player.STATE_ENDED) {
            current.seekTo(0)
        }
        dismissed = false
        current.prepare()
        current.play()
    }

    private fun select(path: String) {
        this.path = path
        dismissed = false
        duration = player?.duration ?: 0L
        video = playbackMime(path)?.startsWith("video/") == true
        if (playingQueue && !store.incognito) store.queue = store.queue.copy(selected = path)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (!switching && playingQueue && mediaItem != null) select(mediaItem.mediaId)
    }

    override fun onPlayerError(error: PlaybackException) {
        if (!playingQueue || (error.errorCode != PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND &&
                error.errorCode != PlaybackException.ERROR_CODE_IO_NO_PERMISSION)) return
        val current = player ?: return
        val failed = current.currentMediaItemIndex
        // Never wrap on an error, even with repeat enabled and every file unavailable.
        if (failed + 1 >= current.mediaItemCount) return
        handler.post {
            if (player !== current || current.playerError !== error || !playingQueue) return@post
            current.seekToDefaultPosition(failed + 1)
            current.prepare()
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_READY) duration = player?.duration ?: 0L
        if (playbackState == Player.STATE_ENDED) save()
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (switching || activePath == null || dismissed || oldPosition.mediaItem?.mediaId != path) return
        if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
            store.save(WatchProgress(path, 0, 0), video)
        } else if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex && duration > 0) {
            store.save(WatchProgress(path, oldPosition.positionMs, duration), video)
        }
    }

    fun save() {
        val current = player ?: return
        if (switching || dismissed || activePath == null || current.duration <= 0) return
        val position = if (current.playbackState == Player.STATE_ENDED) 0L else current.currentPosition
        store.save(WatchProgress(path, position, current.duration), video)
    }

    internal fun forget(path: String) {
        if (path == this.path) dismissed = true
        store.forget(path)
    }

    internal fun setQueue(queue: PlaybackQueue) {
        if (store.incognito) return
        val current = player
        if (playingQueue && current != null && path !in queue.paths && queue.paths.isNotEmpty()) {
            // A removed current row advances to its successor without interrupting a paused session.
            val next = current.currentMediaItemIndex.coerceIn(queue.paths.indices)
            val play = current.playWhenReady
            store.queue = queue
            open(queue.paths[next])
            if (!play) current.pause()
            return
        }
        store.queue = queue
        if (current == null) return
        if (activePath == null || (!playingQueue && path !in queue.paths)) return
        // Editing upcoming tracks must not reset the decoder or the current position.
        playingQueue = path in queue.paths
        current.repeatMode = if (playingQueue) queue.repeat else Player.REPEAT_MODE_OFF
        val order = if (playingQueue) queue.paths else listOf(path)
        val existing = MutableList(current.mediaItemCount) { current.getMediaItemAt(it).mediaId }
        order.forEachIndexed { index, item ->
            val from = existing.indexOf(item)
            if (from < 0) {
                current.addMediaItem(index, media(item))
                existing.add(index, item)
            } else if (from != index) {
                current.moveMediaItem(from, index)
                existing.add(index, existing.removeAt(from))
            }
        }
        if (existing.size > order.size) current.removeMediaItems(order.size, existing.size)
    }

    fun close() {
        releasePlayback()
        stopSelf()
    }

    private fun releasePlayback() {
        save()
        handler.removeCallbacks(checkpoint)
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
        playingQueue = false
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
