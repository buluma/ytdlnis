package com.deniscerri.ytdl.ui.home

import android.content.SharedPreferences
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.deniscerri.ytdl.MainActivity
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.ui.FullscreenPlayer
import com.deniscerri.ytdl.util.Extensions.toStringDuration
import com.deniscerri.ytdl.util.FileUtil
import com.deniscerri.ytdl.util.PlaybackStore
import com.deniscerri.ytdl.util.WatchProgress
import com.deniscerri.ytdl.util.playbackTitle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

internal class ContinueWatching(
    private val activity: MainActivity, root: View, private val owner: LifecycleOwner
) : DefaultLifecycleObserver {
    private val store = PlaybackStore(activity)
    private val section = root.findViewById<View>(R.id.continue_watching)
    private val cards = root.findViewById<LinearLayout>(R.id.watch_cards)
    private var refresh: Job? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == PlaybackStore.RECENT) render()
    }

    init {
        owner.lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        store.prefs.registerOnSharedPreferenceChangeListener(listener)
        render()
    }

    override fun onStop(owner: LifecycleOwner) {
        store.prefs.unregisterOnSharedPreferenceChangeListener(listener)
        refresh?.cancel()
    }

    private fun render() {
        refresh?.cancel()
        if (store.incognito) {
            section.isVisible = false
            return
        }
        refresh = owner.lifecycleScope.launch {
            if (!store.prefs.contains(PlaybackStore.RECENT)) {
                val older = withContext(Dispatchers.IO) { store.olderVideos(activity) }
                if (!store.incognito && !store.prefs.contains(PlaybackStore.RECENT)) {
                    store.prefs.edit().putString(PlaybackStore.RECENT, Json.encodeToString(older)).apply()
                    return@launch
                }
            }
            val items = withContext(Dispatchers.IO) { store.recent.filter { FileUtil.exists(it.path) } }
            cards.removeAllViews()
            items.forEach { addCard(it) }
            section.isVisible = items.isNotEmpty() && !store.incognito
        }
    }

    private fun addCard(item: WatchProgress) {
        val card = activity.layoutInflater.inflate(R.layout.watch_card, cards, false)
        val title = playbackTitle(item.path)
        card.findViewById<TextView>(R.id.watch_title).text = title
        fun time(ms: Long) = (ms / 1000).toInt().toStringDuration(Locale.getDefault())
        card.findViewById<TextView>(R.id.watch_time).text =
            activity.getString(R.string.playback_progress, time(item.position), time(item.duration))
        card.findViewById<ProgressBar>(R.id.watch_progress).progress = item.percent
        card.findViewById<View>(R.id.remove_watch).apply {
            contentDescription = activity.getString(R.string.remove_watched, title)
            setOnClickListener { activity.downloadPlayer?.forget(item.path) }
        }
        card.setOnClickListener { FullscreenPlayer.openDownload(activity, item.path) }
        cards.addView(card)
    }
}
