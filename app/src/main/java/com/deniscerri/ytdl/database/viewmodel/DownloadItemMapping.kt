package com.deniscerri.ytdl.database.viewmodel

import com.deniscerri.ytdl.database.enums.DownloadType
import com.deniscerri.ytdl.database.models.CommandTemplate
import com.deniscerri.ytdl.database.models.DownloadItem
import com.deniscerri.ytdl.database.models.Format
import com.deniscerri.ytdl.database.models.HistoryItem
import com.deniscerri.ytdl.database.models.ResultItem
import java.io.File

internal fun downloadResult(downloadItem: DownloadItem) : ResultItem {
    return ResultItem(
        0,
        downloadItem.url,
        downloadItem.title,
        downloadItem.author,
        downloadItem.duration,
        downloadItem.thumb,
        downloadItem.website,
        downloadItem.playlistTitle,
        downloadItem.allFormats,
        "",
        arrayListOf(),
        downloadItem.playlistURL,
        downloadItem.playlistIndex,
        System.currentTimeMillis()
    )
}

internal fun historyResult(downloadItem: HistoryItem) : ResultItem {
    return ResultItem(
        0,
        downloadItem.url,
        downloadItem.title,
        downloadItem.author,
        downloadItem.duration,
        downloadItem.thumb,
        downloadItem.website,
        "",
        arrayListOf(),
        "",
        arrayListOf(),
        "",
        null,
        System.currentTimeMillis()
    )

}

internal fun emptyResult(url: String) : ResultItem {
    return ResultItem(
        0,
        url,
        "",
        "",
        "",
        "",
        "",
        "",
        arrayListOf(),
        "",
        arrayListOf(),
        "",
        null,
        System.currentTimeMillis()
    )
}


internal fun resolveDownloadType(type: DownloadType, url: String): DownloadType =
    when {
        type != DownloadType.auto -> type
        "music" in url || "audio" in url || "soundcloud" in url -> DownloadType.audio
        else -> DownloadType.video
    }

internal fun subdirectoryTemplate(template: String, folders: Set<String>): String {
    if (folders.isEmpty()) return template
    return buildString {
        append("./")
        if ("website" in folders) append("%(fldr_website|)s/")
        if ("playlist" in folders) append("%(playlist|)s/")
        if ("media_type" in folders) append("%(media_type|)s/")
        append(template.ifBlank { "%(title)s [%(id)s].%(ext)s" })
    }
}

internal fun historyFolder(paths: List<String>, fallback: String): String =
    File(paths.first()).parent?.takeIf { File(it).exists() } ?: fallback

internal fun matchingCommands(templates: List<CommandTemplate>, url: String): String =
    templates.filter { template ->
        template.urlRegex.isEmpty() || template.urlRegex.any { Regex(it).containsMatchIn(url) }
    }.joinToString(" ") { it.content }

internal fun preferredAudioIds(formats: List<Format>, preference: String): ArrayList<String> {
    val choices = preference.split(",").filter { it.isNotEmpty() }.sorted()
    val available = formats.map { it.format_id }.toSortedSet()
    for (id in available) {
        val group = choices.firstOrNull { it.contains(id) } ?: continue
        val tracks = group.split("+")
        if (available.containsAll(tracks)) return ArrayList(tracks)
    }
    return arrayListOf()
}
