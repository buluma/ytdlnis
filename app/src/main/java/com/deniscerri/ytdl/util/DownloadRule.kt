package com.deniscerri.ytdl.util

import android.content.Context
import android.net.ConnectivityManager
import androidx.annotation.Keep
import androidx.preference.PreferenceManager
import com.deniscerri.ytdl.database.enums.DownloadType
import com.deniscerri.ytdl.database.models.Format
import com.deniscerri.ytdl.database.models.VideoPreferences
import com.google.gson.Gson
import com.google.gson.JsonParseException
import java.net.URI
import java.net.URISyntaxException

@Keep
internal data class DownloadRule(
    val type: DownloadType = DownloadType.video,
    val domain: String = "",
    val playlist: String = "",
    val metered: Boolean? = null,
    val quality: String = "",
    val container: String = "",
    val subtitles: String = "",
    val folder: String = "",
    val enabled: Boolean = true
) {
    fun selectPreset(presets: List<Format>) = presets.firstOrNull { it.format_id == quality }?.copy(rulePreset = true)

    fun applySubtitles(prefs: VideoPreferences) {
        if (type != DownloadType.video || subtitles !in listOf("embed", "save", "off")) return
        prefs.embedSubs = subtitles == "embed"
        prefs.writeSubs = subtitles == "save"
        prefs.writeAutoSubs = false
        prefs.burnSubs = false
    }
}

internal inline fun Format.afterFormatRefresh(fallback: () -> Format): Format =
    if (rulePreset == true) this else fallback()

internal fun List<DownloadRule>.matchRule(
    type: DownloadType, url: String, playlist: String, metered: Boolean?
): DownloadRule? {
    if (type != DownloadType.audio && type != DownloadType.video) return null
    val host = try {
        URI(url).host?.trimEnd('.')
    } catch (_: URISyntaxException) {
        null
    }
    return firstOrNull { rule ->
        rule.enabled && rule.type == type &&
            (rule.metered == null || rule.metered == metered) &&
            playlist.contains(rule.playlist, ignoreCase = true) &&
            (rule.domain.isEmpty() || rule.domain.equals(host, ignoreCase = true) ||
                host?.endsWith(".${rule.domain}", ignoreCase = true) == true)
    }
}

internal class DownloadRules(private val context: Context) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    private val gson = Gson()

    var rules: List<DownloadRule>
        get() {
            val json = prefs.getString("download_rules", null) ?: return emptyList()
            return try {
                gson.fromJson(json, Array<DownloadRule>::class.java)?.filterNotNull().orEmpty()
            } catch (_: JsonParseException) {
                android.util.Log.w("DownloadRules", "Could not read saved rules")
                emptyList()
            }
        }
        set(value) {
            prefs.edit().putString("download_rules", gson.toJson(value)).apply()
        }

    fun match(type: DownloadType, url: String, playlist: String): DownloadRule? {
        val candidates = rules
        if (candidates.isEmpty()) return null
        val metered = if (candidates.any { it.enabled && it.type == type && it.metered != null }) {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            manager?.activeNetwork?.let { manager.isActiveNetworkMetered }
        } else null
        return candidates.matchRule(type, url, playlist, metered)
    }
}
