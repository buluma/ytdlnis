package com.deniscerri.ytdl.work

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

@Serializable
internal data class DownloadOutcome(val failure: DownloadIssue?, val retries: Int)

internal data class DownloadHealth(val outcomes: List<DownloadOutcome> = emptyList()) {
    fun record(incognito: Boolean, failure: DownloadIssue?, retries: Int): DownloadHealth {
        if (incognito) return this
        return DownloadHealth((outcomes + DownloadOutcome(failure, retries)).takeLast(100))
    }

    val failures = outcomes.mapNotNull { it.failure }.groupingBy { it }.eachCount()
    val failed = failures.values.sum()
    val failurePercent = if (outcomes.isEmpty()) null else (100.0 * failed / outcomes.size).roundToInt()
    val recovered = outcomes.count { it.retries > 0 && it.failure == null }
    val retries = outcomes.sumOf { it.retries }
}

internal fun stalledIds(active: Set<Long>, lastOutput: Map<Long, Long>, now: Long): Set<Long> =
    active.filterTo(mutableSetOf()) { id -> now - (lastOutput[id] ?: now) >= 120_000L }

// All worker instances share the same lock when appending concurrent completions.
internal object DownloadHealthStore {
    private fun prefs(context: Context) = context.getSharedPreferences("download_health", Context.MODE_PRIVATE)

    fun read(context: Context): DownloadHealth {
        val data = prefs(context).getString("outcomes", null) ?: return DownloadHealth()
        return try {
            DownloadHealth(Json.decodeFromString<List<DownloadOutcome>>(data))
        } catch (_: SerializationException) {
            android.util.Log.w("DownloadHealth", "Could not read download statistics")
            DownloadHealth()
        }
    }

    @Synchronized
    fun record(context: Context, incognito: Boolean, failure: DownloadIssue?, retries: Int) {
        if (incognito) return
        val health = read(context).record(incognito, failure, retries)
        prefs(context).edit { putString("outcomes", Json.encodeToString(health.outcomes)) }
    }

    @Synchronized
    fun clear(context: Context) {
        prefs(context).edit { remove("outcomes") }
    }
}
