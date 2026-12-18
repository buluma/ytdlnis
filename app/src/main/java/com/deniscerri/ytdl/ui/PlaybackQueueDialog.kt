package com.deniscerri.ytdl.ui

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.deniscerri.ytdl.MainActivity
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.util.FileUtil
import com.deniscerri.ytdl.util.PlaybackQueue
import com.deniscerri.ytdl.util.PlaybackStore
import com.deniscerri.ytdl.util.playbackTitle
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class PlaybackQueueDialog(
    private val activity: MainActivity,
    private val playback: DownloadPlayback
) : DefaultLifecycleObserver {
    private val sheet = BottomSheetDialog(activity)
    private val root = activity.layoutInflater.inflate(R.layout.playback_queue, null)
    private val tracks = root.findViewById<RecyclerView>(R.id.playback_tracks)
    private val shuffle = root.findViewById<Chip>(R.id.playback_shuffle)
    private val repeat = root.findViewById<TextView>(R.id.playback_repeat)
    private val resume = root.findViewById<View>(R.id.resume_queue)
    private val clear = root.findViewById<View>(R.id.clear_playback)
    private var queue = playback.store.queue
    private val adapter = Tracks()
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == PlaybackStore.QUEUE) render()
    }

    fun show() {
        sheet.setContentView(root)
        tracks.adapter = adapter
        drag.attachToRecyclerView(tracks)
        clear.setOnClickListener { playback.setQueue(PlaybackQueue()) }
        shuffle.setOnClickListener { playback.setQueue(queue.toggleShuffle()) }
        repeat.setOnClickListener {
            val mode = when (queue.repeat) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            playback.setQueue(queue.copy(repeat = mode))
        }
        resume.setOnClickListener { (queue.selected ?: queue.paths.firstOrNull())?.let(::play) }
        playback.store.prefs.registerOnSharedPreferenceChangeListener(listener)
        activity.lifecycle.addObserver(this)
        sheet.setOnDismissListener {
            activity.lifecycle.removeObserver(this)
            playback.store.prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
        render()
        sheet.show()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        sheet.dismiss()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun render() {
        queue = playback.store.queue
        val empty = queue.paths.isEmpty()
        root.findViewById<View>(R.id.playback_empty).isVisible = empty
        root.findViewById<View>(R.id.queue_modes).isVisible = !empty
        clear.isVisible = !empty
        resume.isVisible = !empty && (!playback.playingQueue || playback.player?.isPlaying != true)
        shuffle.isChecked = queue.original != null
        repeat.setText(when (queue.repeat) {
            Player.REPEAT_MODE_ONE -> R.string.playback_repeat_one
            Player.REPEAT_MODE_ALL -> R.string.playback_repeat_all
            else -> R.string.playback_repeat_off
        })
        adapter.notifyDataSetChanged()
    }

    private fun play(path: String) {
        activity.lifecycleScope.launch {
            val exists = withContext(Dispatchers.IO) { FileUtil.exists(path) }
            if (!sheet.isShowing || path !in queue.paths) return@launch
            if (exists) {
                sheet.dismiss()
                FullscreenPlayer.openDownload(activity, path)
            } else {
                Toast.makeText(activity, R.string.playback_missing, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val drag = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
        override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun onMove(list: RecyclerView, source: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = source.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (from !in queue.paths.indices || to !in queue.paths.indices) return false
            queue = queue.move(from, to)
            adapter.notifyItemMoved(from, to)
            return true
        }

        override fun clearView(list: RecyclerView, holder: RecyclerView.ViewHolder) {
            super.clearView(list, holder)
            if (queue != playback.store.queue) playback.setQueue(queue)
        }
    })

    private class Track(view: View) : RecyclerView.ViewHolder(view)

    private inner class Tracks : RecyclerView.Adapter<Track>() {
        override fun getItemCount() = queue.paths.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
            Track(activity.layoutInflater.inflate(R.layout.playback_track, parent, false))

        @SuppressLint("ClickableViewAccessibility")
        override fun onBindViewHolder(holder: Track, position: Int) {
            val path = queue.paths[position]
            val title = playbackTitle(path)
            val active = path == playback.activePath
            holder.itemView.apply {
                setOnClickListener { play(path) }
                findViewById<TextView>(R.id.track_title).apply {
                    text = if (active) activity.getString(R.string.playback_selected) + " · " + title else title
                    setTypeface(null, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                }
                findViewById<View>(R.id.remove_track).apply {
                    contentDescription = activity.getString(R.string.remove_playback_item, title)
                    setOnClickListener { playback.setQueue(queue.remove(path)) }
                }
                findViewById<View>(R.id.track_drag).setOnTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) drag.startDrag(holder)
                    false
                }
            }
        }
    }
}
