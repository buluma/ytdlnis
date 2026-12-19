package com.deniscerri.ytdl.util.extractors.ytdlp

import com.deniscerri.ytdl.database.models.Format
import com.deniscerri.ytdl.database.models.VideoPreferences

internal data class AudioSelection(val selector: String, val bitrate: String)

internal fun selectAudio(
    format: Format, best: String, worst: String, preferDrc: Boolean, preferredLanguage: String
): AudioSelection {
    var bitrate = ""

    var selector = format.format_id
    if (selector.isBlank() || listOf("0", best, "ba", "best", "", worst, "wa", "worst").contains(selector)) {
        selector = "ba/b"
    } else if (selector.contains("kbps_ytdlnisgeneric")) {
        bitrate = selector.substringBefore("kbps")
        selector = ""
    } else {
        selector += "/ba/b"
    }

    if ((selector.isBlank() || selector == "ba/b") && preferDrc) {
        selector = "ba[format_id$=-drc]/${selector.ifEmpty { "ba/b" }}"
    }

    if ((selector.isBlank() || selector == "ba/b") && preferredLanguage.isNotBlank()) {
        selector = "ba[language^=$preferredLanguage]/${selector.ifEmpty { "ba/b" }}"
    }

    if (selector.matches(".*-[0-9]+.*".toRegex())) {
        selector = if (!format.lang.isNullOrBlank() && format.lang != "None") {
            "ba[format_id~='^(${selector.substringBefore('-')})'][language^=${format.lang}]/ba/b"
        } else {
            "$selector/${selector.substringBefore('-')}"
        }
    }
    return AudioSelection(selector, bitrate)
}

internal data class VideoSelection(val selector: String, val bitrate: String, val multistreams: Boolean)

internal fun selectVideo(
    videoId: String,
    preferences: VideoPreferences,
    formats: List<Format>,
    generic: Boolean,
    language: String = "",
    preferDrc: Boolean = false,
    preferredVideoIds: String = "",
    preferredAudioIds: String = ""
): VideoSelection {
    val multistreams: Boolean
    var alternateAudio = ""
    var audioId = preferences.audioFormatIDs.joinToString("+") { f ->
        val format = formats.find { it.format_id == f }
        format?.run {
            if (this.format_id.matches(".*-[0-9]+".toRegex())) {
                if (!this.lang.isNullOrBlank() && this.lang != "None") {
                    "ba[format_id~='^(${format_id.substringBefore('-')})'][language^=${this.lang}]"
                } else {
                    alternateAudio = format_id.substringBefore('-')
                    this.format_id
                }
            } else {
                this.format_id
            }
        } ?: if (f == "wa") "" else f
    }.ifBlank { "ba" }

    if (preferences.removeAudio) audioId = ""

    var bitrate = ""
    if (audioId.contains("kbps_ytdlnisgeneric")) {
        bitrate = audioId.substringBefore("kbps")
        audioId = ""
    }

    val selector = StringBuilder()
    if (!generic) {
        multistreams = audioId.contains("+")
        // with audio removed
        if (audioId.isBlank()) {
            selector.append("$videoId/bv/b")
        } else {
            //with audio
            selector.append("$videoId+$audioId/")
            if (alternateAudio.isNotBlank()) {
                selector.append("$videoId+$alternateAudio/")
            }
            if (!selector.contains("$videoId+ba")) {
                if (language.isNotEmpty()) {
                    selector.append("$videoId+ba[language^=$language]/")
                } else if (preferDrc) {
                    selector.append("$videoId+ba[format_id$=-drc]/")
                } else {
                    selector.append("$videoId+ba/")
                }
            }
            selector.append("$videoId/b")
        }
    } else {
        val preferredFormatIDs = preferredVideoIds
            .split(",")
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(videoId) }.toMutableList()
        if (!preferredFormatIDs.contains(videoId)) {
            preferredFormatIDs.add(0, videoId)
        }
        // ^ [videoId, preferredID1, preferredID2...]

        val preferredAudioFormatIDs = preferredAudioIds
            .split(",")
            .filter { it.isNotBlank() }
            .ifEmpty {
                val list = mutableListOf<String>()
                if (language.isNotEmpty() && !preferences.removeAudio) list.add("ba[language^=$language]")
                if (preferDrc) list.add("ba[format_id$=-drc]")
                list
            }.toMutableList()
        if (!preferredAudioFormatIDs.contains(audioId) && audioId != "ba") {
            preferredAudioFormatIDs.add(0, audioId)
        }

        if (preferredAudioFormatIDs.contains("wa")) {
            preferredFormatIDs.remove("wa")
        }

        // ^ [audioId, preferredAID1, preferredAID2, ....]
        multistreams = preferredAudioFormatIDs.any { it.contains("+") }

        preferredFormatIDs.forEach { v ->
            preferredAudioFormatIDs.filter { it.isNotBlank() }.forEach { a ->
                selector.append("$v+$a/")
            }
            //build format with just videoformatid and audio if remove audio is not checked
            if (!preferences.removeAudio) {
                //build format with audio with preferred language
                if (language.isNotBlank()) {
                    val al = if (v == "wv") {
                        "$v+wa[language^=$language]/"
                    } else {
                        "$v+ba[language^=$language]/"
                    }
                    if (!selector.contains(al)) selector.append(al)
                }
                //build format with best audio
                if (!selector.contains("$v+ba/") && !selector.contains("wa")) selector.append("$v+ba/")
                //build format with standalone video
                if (v == "wv") {
                    selector.append("w/")
                } else {
                    if (v != "bv") selector.append("$v/")
                }
            }
        }

        if (!selector.endsWith("b/")) {
            //last fallback
            if (selector.isBlank()) {
                selector.append("bv/")
            }

            selector.append("b")
        }

    }
    return VideoSelection(selector.toString().removeSuffix("/"), bitrate, multistreams)
}
