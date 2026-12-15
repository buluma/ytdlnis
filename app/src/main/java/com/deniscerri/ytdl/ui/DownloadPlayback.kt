package com.deniscerri.ytdl.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.preference.PreferenceManager
import com.deniscerri.ytdl.util.VideoPlayerUtil
import com.deniscerri.ytdl.util.resumePosition
import java.security.MessageDigest

// Keep the decoder and position across activity recreation, without retaining the window.
class DownloadPlayback(application: Application) : AndroidViewModel(application) {
    private val positions = application.getSharedPreferences("video_positions", Context.MODE_PRIVATE)
    private val preferences = PreferenceManager.getDefaultSharedPreferences(application)
    private var positionKey: String? = null
    var player: ExoPlayer? = null
        private set
    var path = ""
        private set
    var expanded = false
    var right = true
    var bottom = true

    fun open(uri: Uri, path: String): ExoPlayer {
        val current = player ?: VideoPlayerUtil.buildPlayer(getApplication()).also { player = it }
        if (this.path != path) {
            save()
            this.path = path
            positionKey = if (preferences.getBoolean("incognito", false)) null else {
                MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).joinToString("") { "%02x".format(it) }
            }
            val start = positionKey?.let { positions.getLong(it, 0L) } ?: 0L
            current.setMediaItem(MediaItem.fromUri(uri), start)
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
        save()
        player?.release()
        player = null
        positionKey = null
        path = ""
        expanded = false
    }

    override fun onCleared() = close()
}
