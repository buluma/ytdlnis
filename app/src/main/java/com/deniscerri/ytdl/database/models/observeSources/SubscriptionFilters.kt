package com.deniscerri.ytdl.database.models.observeSources

import android.os.Parcelable
import androidx.annotation.Keep
import com.deniscerri.ytdl.database.models.ResultItem
import kotlinx.parcelize.Parcelize

@Keep
@Parcelize
data class SubscriptionFilters(
    val include: String = "",
    val exclude: String = "",
    val minMinutes: Int = 0,
    val maxMinutes: Int = 0,
    val limit: Int = 0
) : Parcelable {
    fun select(source: List<ResultItem>): List<ResultItem> {
        fun phrases(value: String) = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val required = phrases(include)
        val blocked = phrases(exclude)
        return source.asSequence().filter { item ->
            item.url.isNotBlank() &&
                (required.isEmpty() || required.any { item.title.contains(it, ignoreCase = true) }) &&
                blocked.none { item.title.contains(it, ignoreCase = true) } &&
                matchesDuration(item.duration)
        }.distinctBy { it.url }.take(if (limit > 0) limit else Int.MAX_VALUE).toList()
    }

    private fun matchesDuration(duration: String): Boolean {
        if (minMinutes == 0 && maxMinutes == 0) return true
        val parts = duration.trim().split(':')
        if (parts.size !in 1..3) return false
        var seconds = 0L
        for ((index, part) in parts.withIndex()) {
            val value = part.toIntOrNull() ?: return false
            if (value < 0 || (index > 0 && value >= 60)) return false
            seconds = seconds * 60 + value
        }
        return seconds > 0 && seconds >= minMinutes * 60L && (maxMinutes == 0 || seconds <= maxMinutes * 60L)
    }
}

// Sync must compare against the full feed. A filter is never a request to delete files.
internal fun missingSubscriptionLinks(processed: List<String>, source: List<ResultItem>): Set<String> {
    if (source.isEmpty() || source.any { it.url.isBlank() }) return emptySet()
    return processed.toSet() - source.mapTo(mutableSetOf()) { it.url }
}
