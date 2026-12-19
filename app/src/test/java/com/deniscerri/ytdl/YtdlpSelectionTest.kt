package com.deniscerri.ytdl

import com.deniscerri.ytdl.database.models.Format
import com.deniscerri.ytdl.database.models.VideoPreferences
import com.deniscerri.ytdl.util.extractors.ytdlp.*
import org.junit.Assert.*
import org.junit.Test

class YtdlpSelectionTest {
    private fun audio(id: String, lang: String = "", drc: Boolean = false, preferred: String = "") =
        selectAudio(Format(format_id = id, lang = lang), "Best quality", "Worst quality", drc, preferred)

    @Test fun audioDefaultsAndExplicitIdsKeepFallbacks() {
        for (id in listOf("", "0", "ba", "best", "Worst quality", "wa", "worst")) {
            assertEquals("ba/b", audio(id).selector)
        }
        assertEquals("140/ba/b", audio("140").selector)
        assertEquals("251-2/ba/b/251", audio("251-2").selector)
        assertEquals("ba[format_id~='^(251)'][language^=fr]/ba/b", audio("251-2", "fr").selector)
    }

    @Test fun genericBitrateSortAndDrcPrecedenceArePreserved() {
        assertEquals(AudioSelection("", "128"), audio("128kbps_ytdlnisgeneric"))
        assertEquals("ba[language^=en]/ba/b", audio("best", preferred = "en").selector)
        assertEquals("ba[format_id$=-drc]/ba/b", audio("best", drc = true, preferred = "fr").selector)
    }

    @Test fun concreteVideoKeepsMultipleTracksAndAlternateAudioId() {
        val prefs = VideoPreferences(audioFormatIDs = arrayListOf("140", "251-2"))
        val result = selectVideo("137", prefs, listOf(Format(format_id = "251-2")), generic = false)
        assertEquals("137+140+251-2/137+251/137+ba/137/b", result.selector)
        assertTrue(result.multistreams)
    }

    @Test fun languageTrackUsesBaseIdAndHasStandaloneFallback() {
        val prefs = VideoPreferences(audioFormatIDs = arrayListOf("140-1"))
        val result = selectVideo("137", prefs, listOf(Format(format_id = "140-1", lang = "es")), generic = false)
        assertEquals("137+ba[format_id~='^(140)'][language^=es]/137/b", result.selector)
        assertFalse(result.multistreams)
    }

    @Test fun genericVideoRespectsPreferredIdOrderAndLanguage() {
        val result = selectVideo("bv", VideoPreferences(), emptyList(), generic = true,
            language = "fr", preferredVideoIds = "137,248", preferredAudioIds = "140")
        assertEquals("bv+140/bv+ba[language^=fr]/bv+ba/137+140/137+ba[language^=fr]/137+ba/137/248+140/248+ba[language^=fr]/248+ba/248/b", result.selector)
    }

    @Test fun silentSelectionsAvoidAddingDefaultAudio() {
        val prefs = VideoPreferences(removeAudio = true)
        assertEquals("137/bv/b", selectVideo("137", prefs, emptyList(), false).selector)
        assertEquals("bv/b", selectVideo("bv", prefs, emptyList(), true).selector)
    }
}
