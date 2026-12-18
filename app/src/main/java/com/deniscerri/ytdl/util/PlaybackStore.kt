package com.deniscerri.ytdl.util

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.preference.PreferenceManager
import com.deniscerri.ytdl.database.DBManager
import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal fun playbackUri(path: String): Uri =
    if (path.startsWith("content://")) Uri.parse(path) else Uri.fromFile(File(path))

internal fun playbackTitle(path: String) = playbackUri(path).lastPathSegment.orEmpty().substringAfterLast('/')

internal fun Context.playbackMime(path: String): String? {
    val uri = playbackUri(path)
    val extension = uri.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()
    return try {
        contentResolver.getType(uri)?.takeUnless { it == "application/octet-stream" }
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
    } catch (_: SecurityException) {
        null
    }
}

internal class PlaybackStore(context: Context) {
    val prefs = context.getSharedPreferences("video_positions", Context.MODE_PRIVATE)
    private val settings = PreferenceManager.getDefaultSharedPreferences(context)
    val incognito get() = settings.getBoolean("incognito", false)

    private inline fun <reified T> read(key: String, fallback: T): T {
        val value = prefs.getString(key, null) ?: return fallback
        return try {
            Json.decodeFromString<T>(value)
        } catch (_: SerializationException) {
            fallback
        }
    }

    var queue: PlaybackQueue
        get() = read(QUEUE, PlaybackQueue())
        set(value) {
            if (!incognito) prefs.edit().putString(QUEUE, Json.encodeToString(value)).apply()
        }

    val recent: List<WatchProgress> get() = read(RECENT, emptyList())

    // Preserve the original per-file keys so pre-queue downloads still resume.
    private fun key(path: String) = MessageDigest.getInstance("SHA-256")
        .digest(path.toByteArray()).joinToString("") { "%02x".format(it) }

    // Older versions stored only hashes. Match those once against local video history, newest first.
    fun olderVideos(context: Context): List<WatchProgress> {
        val saved = prefs.all.filterValues { it is Long }
        if (saved.isEmpty()) return emptyList()
        val dao = DBManager.getInstance(context).historyDao
        return dao.getHistoryIDsSortedByTime("", "video", "", "DESC").asSequence()
            .flatMap { row ->
                row.downloadPath.asSequence().mapNotNull { path ->
                    val position = saved[key(path)] as? Long ?: return@mapNotNull null
                    val duration = dao.getHistoryItem(row.id)?.duration ?: return@mapNotNull null
                    savedVideoProgress(path, position, duration)
                }
            }.distinctBy { it.path }.take(20).toList()
    }

    fun start(path: String) = if (incognito) 0L else prefs.getLong(key(path), 0L)

    fun save(item: WatchProgress, video: Boolean) {
        if (incognito) return
        val edit = prefs.edit()
        val position = resumePosition(item.position, item.duration)
        if (position == 0L) edit.remove(key(item.path)) else edit.putLong(key(item.path), position)
        if (video) edit.putString(RECENT, Json.encodeToString(recordProgress(recent, item)))
        edit.apply()
    }

    fun forget(path: String) = save(WatchProgress(path, 0, 0), true)

    companion object {
        const val RECENT = "continue_watching"
        const val QUEUE = "playback_queue"
    }
}
