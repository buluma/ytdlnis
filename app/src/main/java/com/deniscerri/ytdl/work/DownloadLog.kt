package com.deniscerri.ytdl.work

import com.deniscerri.ytdl.database.models.DownloadItem
import com.deniscerri.ytdl.database.models.LogItem
import com.deniscerri.ytdl.database.repository.LogRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class DownloadLog(
    private val mode: DownloadLogging,
    private val entry: LogItem,
    private val insert: suspend (LogItem) -> Long,
    private val update: suspend (String, Long, Boolean) -> Unit
) {
    private val buffer = if (mode == DownloadLogging.ERRORS) StringBuilder(entry.content) else null

    suspend fun start(): Long? {
        if (mode != DownloadLogging.ALL) return null
        entry.id = insert(entry)
        return entry.id
    }

    fun progress(scope: CoroutineScope, line: String) {
        if (mode == DownloadLogging.ALL) {
            scope.launch { update(line, entry.id, false) }
        } else {
            buffer?.appendLine(line)
        }
    }

    suspend fun failure(message: String): Long? = when (mode) {
        DownloadLogging.NONE -> null
        DownloadLogging.ALL -> {
            update(message, entry.id, false)
            entry.id
        }
        DownloadLogging.ERRORS -> insert(entry.copy(content = checkNotNull(buffer).appendLine(message).toString()))
    }

    suspend fun success(output: String) {
        if (mode == DownloadLogging.ALL) update(entry.content + output, entry.id, true)
    }
}

internal fun LogRepository.downloadLog(item: DownloadItem, enabled: Boolean, command: String): DownloadLog {
    val header = "Downloading:\nTitle: ${item.title}\nURL: ${item.url}\nType: ${item.type}\nCommand:\n$command \n\n"
    val entry = LogItem(
        0, item.title.ifBlank { item.playlistTitle.ifEmpty { item.url } },
        header, item.format, item.type, System.currentTimeMillis()
    )
    return DownloadLog(downloadLogging(item.incognito, enabled), entry, ::insert, ::update)
}
