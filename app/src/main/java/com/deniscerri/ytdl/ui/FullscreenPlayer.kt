package com.deniscerri.ytdl.ui

import android.app.Activity
import android.app.Dialog
import android.net.Uri
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import com.deniscerri.ytdl.MainActivity
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.util.FileUtil
import com.deniscerri.ytdl.util.VideoPlayerUtil
import com.deniscerri.ytdl.util.isPlayableMedia
import java.io.File

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object FullscreenPlayer {
    fun openDownload(activity: Activity, path: String) {
        val uri = if (path.startsWith("content://")) Uri.parse(path) else Uri.fromFile(File(path))
        val extension = uri.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()
        val mime = activity.contentResolver.getType(uri)?.takeUnless { it == "application/octet-stream" }
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
        if (!isPlayableMedia(mime) || activity !is LifecycleOwner) {
            FileUtil.openFileIntent(activity, path)
            return
        }

        if (activity is MainActivity) {
            activity.downloadPlayer?.let {
                if (mime?.startsWith("video/") == true) {
                    it.open(uri, path) {
                        openFullscreenDownload(activity, uri, path)
                    }
                    return
                }
                it.close()
            }
        }

        openFullscreenDownload(activity, uri, path)
    }

    private fun <T> openFullscreenDownload(activity: T, uri: Uri, path: String) where T : Activity, T : LifecycleOwner {
        val player = VideoPlayerUtil.buildPlayer(activity)
        player.setMediaItem(MediaItem.fromUri(uri))
        show(activity, activity, player, uri.lastPathSegment.orEmpty().substringAfterLast('/')) {
            FileUtil.openFileIntent(activity, path)
        }
        player.prepare()
        player.play()
    }

    fun show(
        activity: Activity,
        owner: LifecycleOwner,
        player: Player,
        title: String,
        preview: PlayerView? = null,
        openExternal: () -> Unit
    ) {
        val dialog = Dialog(activity, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        val content = dialog.layoutInflater.inflate(R.layout.fullscreen_player, null)
        dialog.setContentView(content)
        val window = requireNotNull(dialog.window)
        val view = content.findViewById<PlayerView>(R.id.video_view)
        val header = content.findViewById<View>(R.id.player_header)
        ViewCompat.setOnApplyWindowInsetsListener(content) { _, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            header.setPadding(cutout.left, cutout.top, cutout.right, 0)
            insets
        }
        content.findViewById<TextView>(R.id.player_title).text = title
        content.findViewById<View>(R.id.exit_player).setOnClickListener { dialog.dismiss() }
        content.findViewById<View>(R.id.open_external_player).setOnClickListener {
            player.pause()
            dialog.dismiss()
            openExternal()
        }
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener {
            header.visibility = it
        })
        view.setErrorMessageProvider {
            android.util.Pair.create(it.errorCode, activity.getString(R.string.playback_failed))
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                view.keepScreenOn = isPlaying
            }
        }
        val observer = object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                if (preview == null) player.pause()
            }

            override fun onDestroy(owner: LifecycleOwner) {
                dialog.dismiss()
            }
        }
        owner.lifecycle.addObserver(observer)
        player.addListener(listener)
        view.keepScreenOn = player.isPlaying
        PlayerView.switchTargetView(player, preview, view)
        dialog.setOnDismissListener {
            owner.lifecycle.removeObserver(observer)
            player.removeListener(listener)
            if (preview == null) {
                view.player = null
                player.release()
            } else if (owner.lifecycle.currentState != Lifecycle.State.DESTROYED) {
                PlayerView.switchTargetView(player, view, preview)
                preview.setFullscreenButtonState(false)
            }
        }
        dialog.show()
        WindowCompat.getInsetsController(window, view).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        view.showController()
    }
}
