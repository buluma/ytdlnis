package com.deniscerri.ytdl.ui

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.forEach
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.ui.PlayerView
import com.deniscerri.ytdl.MainActivity
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.util.FileUtil
import com.deniscerri.ytdl.util.miniPlayerSize
import kotlin.math.abs
import kotlin.math.roundToInt

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class DownloadPlayer(private val activity: MainActivity) : DefaultLifecycleObserver, Player.Listener {
    private val playback = ViewModelProvider(activity)[DownloadPlayback::class.java]
    private val host = activity.findViewById<FrameLayout>(android.R.id.content)
    private val viewport = activity.findViewById<View>(R.id.frame_layout)
    private val bounds = Rect()
    private val density = activity.resources.displayMetrics.density
    private val pipSupported = Build.VERSION.SDK_INT >= 26 &&
        activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private val pip get() = pipSupported && activity.isInPictureInPictureMode
    private val fullscreen get() = playback.expanded && !pip
    private val floating get() = !playback.expanded && !pip
    private var session: MediaSession? = null
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = expand(false)
    }
    private val panel by lazy {
        activity.layoutInflater.inflate(R.layout.download_player, host, false).apply {
            isSaveFromParentEnabled = false
            findViewById<View>(R.id.dismiss_video).setOnClickListener { close() }
            findViewById<View>(R.id.exit_player).setOnClickListener { expand(false) }
            findViewById<View>(R.id.expand_video).setOnClickListener { expand(true) }
            findViewById<View>(R.id.open_external_player).setOnClickListener {
                val path = playback.path
                close()
                FileUtil.openFileIntent(activity, path)
            }
            findViewById<View>(R.id.toggle_video).setOnClickListener {
                val player = playback.player ?: return@setOnClickListener
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                if (player.isPlaying) player.pause() else {
                    player.prepare()
                    player.play()
                }
            }
            enableDragging(findViewById(R.id.mini_controls))
        }
    }
    private val video by lazy { panel.findViewById<PlayerView>(R.id.video_view) }
    private val header by lazy { panel.findViewById<View>(R.id.player_header) }
    private val controls by lazy { panel.findViewById<ViewGroup>(R.id.mini_controls) }
    private val hideButtons = Runnable { controls.forEach { it.isVisible = false } }

    private fun showButtons() {
        controls.removeCallbacks(hideButtons)
        controls.forEach { it.isVisible = true }
        if (floating && playback.player?.isPlaying == true) controls.postDelayed(hideButtons, 3000)
    }

    init {
        activity.lifecycle.addObserver(this)
        viewport.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> layout() }
        if (playback.player != null) attach()
    }

    fun open(uri: Uri, path: String) {
        val first = playback.player == null
        playback.open(uri, path)
        if (first) attach() else updateMode()
        startSession()
    }

    private fun attach() {
        ViewCompat.setOnApplyWindowInsetsListener(header) { view, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            view.setPadding(cutout.left, cutout.top, cutout.right, 0)
            insets
        }
        host.addView(panel)
        video.player = playback.player
        video.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener {
            header.isVisible = fullscreen && it == View.VISIBLE
        })
        video.setErrorMessageProvider {
            android.util.Pair.create(it.errorCode, activity.getString(R.string.playback_failed))
        }
        playback.player?.addListener(this)
        updateMode()
        updateControls()
    }

    private fun startSession() {
        val player = playback.player ?: return
        if (session == null) session = MediaSession.Builder(activity, player).build()
    }

    override fun onStart(owner: LifecycleOwner) = startSession()

    override fun onPause(owner: LifecycleOwner) = playback.save()

    override fun onStop(owner: LifecycleOwner) {
        session?.release()
        session = null
        if (!activity.isChangingConfigurations) playback.player?.pause()
        playback.save()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        back.remove()
        playback.player?.let {
            it.removeListener(this)
            video.player = null
        }
    }

    fun pause() {
        playback.player?.pause()
    }

    fun close() {
        val player = playback.player ?: return
        player.removeListener(this)
        session?.release()
        session = null
        video.player = null
        if (fullscreen) expand(false)
        controls.removeCallbacks(hideButtons)
        host.removeView(panel)
        playback.close()
        updatePip()
    }

    private fun expand(value: Boolean) {
        playback.expanded = value
        updateMode()
    }

    fun updateMode() {
        if (playback.player == null) return
        back.remove()
        back.isEnabled = fullscreen
        if (fullscreen) activity.onBackPressedDispatcher.addCallback(back)
        val bars = WindowCompat.getInsetsController(activity.window, host)
        if (fullscreen) bars.hide(WindowInsetsCompat.Type.systemBars())
        else if (!pip) bars.show(WindowInsetsCompat.Type.systemBars())
        panel.findViewById<TextView>(R.id.player_title).text = Uri.decode(playback.path).substringAfterLast('/')
        controls.isVisible = floating
        showButtons()
        video.useController = fullscreen
        header.isVisible = fullscreen
        if (fullscreen) video.showController()
        layout()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.contains(Player.EVENT_VIDEO_SIZE_CHANGED)) layout()
        if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) || events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) {
            if (!player.isPlaying) playback.save()
            updateControls()
        }
    }

    private fun updateControls() {
        val playing = playback.player?.isPlaying == true
        panel.keepScreenOn = playing
        showButtons()
        panel.findViewById<ImageButton>(R.id.toggle_video).apply {
            setImageResource(if (playing) R.drawable.ic_lyrics_pause else R.drawable.ic_lyrics_play)
            setContentDescription(context.getString(if (playing) R.string.pause else R.string.play_video))
        }
        updatePip()
    }

    private val ratio: Float get() {
        val size = playback.player?.videoSize ?: return 16f / 9
        return if (size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 16f / 9
    }

    private fun layout() {
        if (playback.player == null) return
        if (!floating) {
            panel.x = 0f
            panel.y = 0f
            panel.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        } else {
            if (viewport.width == 0 || viewport.height == 0) return
            viewport.getDrawingRect(bounds)
            host.offsetDescendantRectToMyCoords(viewport, bounds)
            val margin = minOf((12 * density).roundToInt(), bounds.width() / 4, bounds.height() / 4)
            bounds.inset(margin, margin)
            val (width, height) = miniPlayerSize(minOf(bounds.width(), (224 * density).roundToInt()),
                minOf(bounds.height(), (256 * density).roundToInt()), ratio.coerceIn(0.56f, 2.1f))
            panel.layoutParams = FrameLayout.LayoutParams(width, height)
            panel.x = (if (playback.right) bounds.right - width else bounds.left).toFloat()
            panel.y = (if (playback.bottom) bounds.bottom - height else bounds.top).toFloat()
        }
        updatePip()
    }

    private fun enableDragging(controls: View) {
        val slop = ViewConfiguration.get(activity).scaledTouchSlop
        var offsetX = 0f
        var offsetY = 0f
        var dragging = false
        controls.setOnClickListener {
            if (panel.findViewById<View>(R.id.expand_video).isVisible) expand(true) else showButtons()
        }
        controls.setOnTouchListener { view, event ->
            val x = event.rawX - offsetX
            val y = event.rawY - offsetY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    offsetX = event.rawX - panel.x
                    offsetY = event.rawY - panel.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(x - panel.x) > slop || abs(y - panel.y) > slop) dragging = true
                    if (dragging) {
                        panel.x = x.coerceIn(bounds.left.toFloat(), (bounds.right - panel.width).coerceAtLeast(bounds.left).toFloat())
                        panel.y = y.coerceIn(bounds.top.toFloat(), (bounds.bottom - panel.height).coerceAtLeast(bounds.top).toFloat())
                    }
                }
                MotionEvent.ACTION_UP -> if (dragging) {
                    playback.right = panel.x + panel.width / 2 >= bounds.centerX()
                    playback.bottom = panel.y + panel.height / 2 >= bounds.centerY()
                    layout()
                } else view.performClick()
                MotionEvent.ACTION_CANCEL -> layout()
            }
            true
        }
    }

    private fun updatePip() {
        if (!pipSupported || Build.VERSION.SDK_INT < 26 || activity.isFinishing) return
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational((ratio.coerceIn(0.42f, 2.38f) * 1000).roundToInt(), 1000))
        if (Build.VERSION.SDK_INT >= 31) params.setAutoEnterEnabled(playback.player?.isPlaying == true)
        activity.setPictureInPictureParams(params.build())
    }

    fun onUserLeave() {
        if (Build.VERSION.SDK_INT in 26..30 && pipSupported && !pip && playback.player?.isPlaying == true) {
            activity.enterPictureInPictureMode(PictureInPictureParams.Builder().build())
        }
    }
}
