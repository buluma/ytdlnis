package com.deniscerri.ytdl.util.extractors.ytdlp

import com.deniscerri.ytdl.core.models.YTDLRequest
import java.io.File
import java.util.StringJoiner

internal fun StringJoiner.addOption(vararg elements: Any) {
    this.add(elements.first().toString())
    if (elements.size > 1) {
        for (el in elements.drop(1)) {
            val arg = el.toString()
                // not escaped here: it would change the text of every command (the \s, \d in the metadata
                // regexes), which shows in logs and breaks the history duplicate check against older
                // downloads. Values that can contain backslashes escape them themselves (MetadataTag.setFieldArg).
                //.replace("\\", "\\\\")
                .replace("\"", "\\\"")

            this.add("\"$arg\"")
        }
    }
}

internal fun YTDLRequest.commandText(): String {
    var command = buildCommand().joinToString(" ") { if (it.startsWith("-")) it else "\"$it\"" }
        .replace("\"\"", "\" \"")
    val configs = "--config(-locations)? \"(.*?)\"".toRegex().findAll(command)
    for (match in configs) {
        val contents = runCatching { File(match.groupValues[2]).readText() }.getOrDefault("")
        command = command.replace(match.value, contents)
    }
    return command
}

internal fun StringJoiner.addSections(cuts: String, filename: String, forceKeyframes: Boolean, merge: Boolean): String {
    val sections = cuts.split(";").filter { it.isNotBlank() }
    sections.forEach {
        addOption("--download-sections", "*${it.substringBefore(' ')}")
    }
    if (sections.isNotEmpty() && forceKeyframes && !toString().contains("--force-keyframes-at-cuts")) {
        addOption("--force-keyframes-at-cuts")
    }
    if (sections.size <= 1) return filename
    if (merge) addOption("--use-postprocessor", "SectionMerge:when=post_process;count=${sections.size}")
    return "%(autonumber)d. $filename [%(section_start>%H∶%M∶%S)s]"
}

internal fun copyStreamArgs(cropValues: String, codec: String, removeAudio: Boolean, outputContainer: String): String {
    var copyStream = ""

    if (cropValues.isNotBlank()){
        val parts = cropValues.split(":")
        if (parts.size >= 6) {
            val x = parts[0].toIntOrNull() ?: 0
            val y = parts[1].toIntOrNull() ?: 0
            val w = parts[2].toIntOrNull() ?: 0
            val h = parts[3].toIntOrNull() ?: 0
            val refW = parts[4].toIntOrNull() ?: 0
            val refH = parts[5].toIntOrNull() ?: 0

            if (w > 0 && h > 0) {
                val setting = when {
                    codec.contains("vp9", true) -> "-c:v libvpx-vp9"
                    codec.contains("av1", true) -> "-c:v libaom-av1"
                    codec.contains("hevc", true) -> "-c:v libx265 -preset veryfast"
                    else -> "-c:v libx264 -preset veryfast"
                }

                copyStream = "$setting -vf crop=($w/$refW)*iw:($h/$refH)*ih:($x/$refW)*iw:($y/$refH)*ih"
            }
        }
    }

    if (removeAudio && outputContainer != "gif") {
        if (copyStream.isBlank()) {
            copyStream = "-c copy"
        }
        copyStream = "$copyStream -an"
    }
    return copyStream
}
