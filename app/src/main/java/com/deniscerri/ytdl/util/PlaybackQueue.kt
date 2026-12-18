package com.deniscerri.ytdl.util

import kotlinx.serialization.Serializable

@Serializable
internal data class PlaybackQueue(
    val paths: List<String> = emptyList(),
    val selected: String? = null,
    val original: List<String>? = null,
    val repeat: Int = 0
) {
    fun enqueue(items: List<String>, current: String?, next: Boolean): PlaybackQueue {
        val incoming = items.distinct().filter { it != current }
        fun insert(order: List<String>): List<String> {
            val list = order.toMutableList()
            if (current != null && current !in list) list.add(0, current)
            if (next) {
                list.removeAll(incoming.toSet())
                list.addAll(list.indexOf(current) + 1, incoming)
            } else {
                list.addAll(incoming - list.toSet())
            }
            return list
        }
        return copy(paths = insert(paths), original = original?.let(::insert),
            selected = current ?: if (next) null else selected)
    }

    fun move(from: Int, to: Int) = copy(paths = paths.toMutableList().apply {
        add(to, removeAt(from))
    })

    fun remove(path: String) = copy(paths = paths - path, original = original?.minus(path),
        selected = selected?.takeUnless { it == path })

    // Keep the displayed order identical to the player's actual order, including explicit Play next edits.
    fun toggleShuffle(): PlaybackQueue {
        if (original != null) return copy(paths = original, original = null)
        val first = listOfNotNull(selected)
        return copy(paths = first + (paths - first.toSet()).shuffled(), original = paths)
    }
}

@Serializable
internal data class WatchProgress(val path: String, val position: Long, val duration: Long) {
    val percent: Int get() = if (duration > 0) (100.0 * position / duration).toInt().coerceIn(0, 100) else 0
}

internal fun recordProgress(previous: List<WatchProgress>, item: WatchProgress): List<WatchProgress> {
    val others = previous.filterNot { it.path == item.path }
    return if (resumePosition(item.position, item.duration) == 0L) others else (listOf(item) + others).take(20)
}

internal fun savedVideoProgress(path: String, position: Long, time: String): WatchProgress? {
    val fields = time.split(':')
    if (fields.size !in 2..3) return null
    val seconds = fields.fold(0L) { value, part ->
        val number = part.toIntOrNull() ?: return null
        value * 60 + number
    }
    val duration = seconds * 1000
    return if (resumePosition(position, duration) > 0) WatchProgress(path, position, duration) else null
}
