package com.deniscerri.ytdl.util

import android.content.Context
import android.view.View
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.doOnLayout
import androidx.core.view.updateLayoutParams
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.deniscerri.ytdl.database.models.ResultItem
import com.deniscerri.ytdl.database.viewmodel.ResultViewModel
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object VideoPlayerUtil {
    private const val MINIMUM_BUFFER_DURATION = 1000 * 5 //exo default is 50s

    /**
     * Sizes a 16:9 video preview frame (a ConstraintLayout child) to the video: landscape videos keep 16:9,
     * portrait / square ones get a taller frame, up to 60% of the screen height.
     */
    fun fitPreviewFrame(frame: View, videoRatio: Float) {
        frame.doOnLayout {
            val maxHeight = frame.resources.displayMetrics.heightPixels * 0.6f
            val previewRatio = max(videoRatio, frame.width / maxHeight).coerceAtMost(16f / 9)
            frame.updateLayoutParams<ConstraintLayout.LayoutParams> { dimensionRatio = "H,$previewRatio:1" }
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    suspend fun previewSource(context: Context, item: ResultItem, results: ResultViewModel): MediaSource {
        val cached = cachedPreviewUrls(item.urls, item.creationTime, System.currentTimeMillis() / 1000)
        val urls = cached.ifEmpty {
            withContext(Dispatchers.IO) { results.getStreamingUrlAndChapters(item.url).first }
        }.filterNot { it.isBlank() }
        require(urls.isNotEmpty()) { "No preview streams available" }
        val factory = DefaultMediaSourceFactory(context.applicationContext)
        val media = MediaItem.Builder().setUri(urls.first())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(item.title).build())
            .build()
        val video = factory.createMediaSource(media)
        if (urls.size != 2) return video
        return MergingMediaSource(video, factory.createMediaSource(MediaItem.fromUri(urls[1])))
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun buildPlayer(context: Context, backgroundPlayback: Boolean = false) : ExoPlayer {
        val dataSourceFactory = DefaultDataSource.Factory(context)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val loadControl = DefaultLoadControl.Builder()
            // cache the last three minutes
            .setBackBuffer(1000 * 60 * 3, true)
            .setBufferDurationsMs(
                MINIMUM_BUFFER_DURATION,
                max(50 * 1000, MINIMUM_BUFFER_DURATION),
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .build()

        return ExoPlayer.Builder(context)
            .setUsePlatformDiagnostics(false)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setTrackSelector(DefaultTrackSelector(context))
            .setHandleAudioBecomingNoisy(true)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, backgroundPlayback)
            .setWakeMode(if (backgroundPlayback) C.WAKE_MODE_NETWORK else C.WAKE_MODE_NONE)
            .build()
            .apply {
                skipSilenceEnabled = false
                playbackParameters = PlaybackParameters(1f, 1.0f)
            }
    }
}