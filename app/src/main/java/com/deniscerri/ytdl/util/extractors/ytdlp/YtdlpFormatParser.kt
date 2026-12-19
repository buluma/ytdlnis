package com.deniscerri.ytdl.util.extractors.ytdlp

import com.deniscerri.ytdl.database.models.Format
import com.deniscerri.ytdl.util.Extensions.getStringByAny
import com.deniscerri.ytdl.util.Extensions.readJsonValue
import com.google.gson.Gson
import com.google.gson.stream.JsonReader
import org.json.JSONArray
import org.json.JSONObject

internal fun parseFormatStream(reader: JsonReader): ArrayList<Format> {
    val formats = arrayListOf<Format>()
    val seenFormatIds = HashSet<String>()

    reader.beginArray()
    while (reader.hasNext()) {
        val obj = readFormatObject(reader) // builds one JSONObject, keep-list filtered

        val id = obj.optString("format_id").ifBlank { obj.optString("itag") }
        if (id.isNotBlank() && !seenFormatIds.add(id)) {
            continue // duplicate - discard immediately, never converted to Format
        }

        val formatProper = parseOneFormat(obj) ?: continue
        formats.add(formatProper)
        // `obj` falls out of scope here - eligible for GC immediately,
        // nothing keeps N of them alive at once
    }
    reader.endArray()

    formats.reverse()
    return formats
}

private fun readFormatObject(reader: JsonReader): JSONObject {
    val obj = JSONObject()
    reader.beginObject()
    while (reader.hasNext()) {
        val name = reader.nextName()
        obj.put(name, readJsonValue(reader))
    }
    reader.endObject()
    return obj
}

private fun parseOneFormat(format: JSONObject): Format? {
    runCatching {
        if (format.get("filesize").toString() == "None") format.remove("filesize")
    }
    runCatching {
        if (format.get("filesize_approx").toString() == "None") format.remove("filesize_approx")
    }

    val exactSize = format.optLong("filesize").takeIf { it > 0L }
    val reportedApprox = format.optLong("filesize_approx").takeIf { it > 0L }

    runCatching {
        if (format.get("format_note").toString() == "null") format.remove("format_note")
    }

    val formatProper = Gson().fromJson(format.toString(), Format::class.java)
    if (formatProper.format_note == null) formatProper.format_note = ""

    formatProper.filesize = exactSize ?: reportedApprox ?: 0
    formatProper.isFilesizeApprox = exactSize == null

    val resolution = format.optString("resolution")
    if (format.has("format_note")) {
        if (!formatProper.format_note.contains("audio only", true)) {
            formatProper.format_note = format.getString("format_note")
        } else {
            if (!formatProper.format_note.endsWith("audio", true)) {
                formatProper.format_note = format.getString("format_note").uppercase().removeSuffix("AUDIO").trim() + " AUDIO"
            }
        }
        if (!resolution.isNullOrBlank() && resolution != "audio only") {
            formatProper.format_note = "${formatProper.format_note} (${resolution})"
        }
    }

    if (formatProper.format_note.contains("storyboard", ignoreCase = true)) return null

    formatProper.format_note = formatProper.format_note.trim()
    formatProper.container = format.getString("ext")
    if (formatProper.tbr == "None") formatProper.tbr = ""
    if (!formatProper.tbr.isNullOrBlank()) {
        formatProper.tbr += "k"
    }

    if (formatProper.vcodec.isNullOrEmpty() || formatProper.vcodec == "null") {
        if (formatProper.acodec.isNullOrEmpty() || formatProper.acodec == "null") {
            formatProper.vcodec = format.getStringByAny("video_ext", "ext").ifEmpty { "unknown" }
        }
    }

    return formatProper
}


internal fun parseYTDLFormats(formatsInJSON: JSONArray?) : ArrayList<Format> {
    val formats = arrayListOf<Format>()

    if (formatsInJSON != null) {
        for (f in formatsInJSON.length() - 1 downTo 0){
            val formatRaw = formatsInJSON.getJSONObject(f)
            val format = parseOneFormat(formatRaw) ?: continue
            formats.add(format)
        }
    }
    return formats
}
