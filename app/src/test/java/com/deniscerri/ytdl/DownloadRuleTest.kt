package com.deniscerri.ytdl

import com.deniscerri.ytdl.database.enums.DownloadType
import com.deniscerri.ytdl.database.models.Format
import com.deniscerri.ytdl.database.models.VideoPreferences
import com.deniscerri.ytdl.util.afterFormatRefresh
import com.deniscerri.ytdl.util.DownloadRule
import com.deniscerri.ytdl.util.matchRule
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class DownloadRuleTest {
    private val rule = DownloadRule(domain = "Example.org", container = "mp4")
    private fun match(url: String, playlist: String = "", metered: Boolean? = null,
                      rules: List<DownloadRule> = listOf(rule), type: DownloadType = DownloadType.video) =
        rules.matchRule(type, url, playlist, metered)

    @Test fun matchesOnlyHostOrSubdomains() {
        assertEquals(rule, match("https://example.org:8443/watch"))
        assertEquals(rule, match("https://m.EXAMPLE.org/watch"))
        assertNull(match("https://notexample.org"))
        assertNull(match("https://example.org.evil.com"))
        assertNull(match("https://example.org@evil.com/example.org"))
        assertNull(match("not a url"))
    }

    @Test fun requiresAllConditionsAndKnownNetwork() {
        val specific = rule.copy(playlist = "Concert", metered = true)
        val rules = listOf(specific)
        val url = "https://example.org"
        assertEquals(specific, match(url, "Live concerts", true, rules))
        assertNull(match(url, "Concert", false, rules))
        assertNull(match(url, "Concert", null, rules))
        assertNull(match(url, "", true, rules))
        assertNull(match("https://other.org", "Concert", true, rules))
    }

    @Test fun firstEnabledRuleWinsWithoutChangingOtherTypes() {
        val fallback = rule.copy(domain = "", container = "mkv")
        val rules = listOf(rule.copy(enabled = false), fallback, rule)
        assertEquals(fallback, match("https://example.org", rules = rules))
        assertNull(match("https://example.org", rules = rules, type = DownloadType.audio))
        assertNull(match("https://example.org", rules = rules, type = DownloadType.command))
        assertNull(match("https://example.org", rules = emptyList()))
    }

    @Test fun subtitleOverridesResetConflictingOptionsOnlyWhenSpecified() {
        val prefs = VideoPreferences(writeAutoSubs = true, burnSubs = true)
        rule.applySubtitles(prefs)
        assertTrue(prefs.writeAutoSubs && prefs.burnSubs)
        rule.copy(subtitles = "save").applySubtitles(prefs)
        assertTrue(prefs.writeSubs)
        assertFalse(prefs.burnSubs || prefs.writeAutoSubs || prefs.embedSubs)
        rule.copy(subtitles = "embed").applySubtitles(prefs)
        assertTrue(prefs.embedSubs)
        assertFalse(prefs.writeSubs)
        rule.copy(subtitles = "off").applySubtitles(prefs)
        assertFalse(prefs.embedSubs || prefs.writeSubs || prefs.writeAutoSubs || prefs.burnSubs)
    }

    @Test fun qualitySurvivesMetadataRefreshUntilReplacedManually() {
        val preset = Format(format_id = "720p_ytdlnisgeneric")
        val selected = requireNotNull(rule.copy(quality = preset.format_id).selectPreset(listOf(preset)))
        val restored = Gson().fromJson(Gson().toJson(selected), Format::class.java)
        val fallback = Format(format_id = "best")
        assertSame(restored, restored.afterFormatRefresh { fallback })
        assertSame(fallback, preset.afterFormatRefresh { fallback })
        assertNull(rule.selectPreset(listOf(preset)))
    }

    @Test fun presetsSurvivePersistenceInPriorityOrder() {
        val audio = DownloadRule(type = DownloadType.audio, quality = "128kbps_ytdlnisgeneric",
            folder = "content://example/tree/audio", metered = false)
        val rules = listOf(audio, rule)
        assertEquals(rules, Gson().fromJson(Gson().toJson(rules), Array<DownloadRule>::class.java).toList())
        assertEquals(audio, match("https://example.org", metered = false, rules = rules, type = DownloadType.audio))
    }
}
