package com.deniscerri.ytdl.database.viewmodel

import com.deniscerri.ytdl.database.viewmodel.DownloadViewModel.PausedAllDownloadsState

internal fun queueControlState(
    active: Int, queuedTotal: Int, paused: Int, queuedPaused: Int, processing: Boolean
): PausedAllDownloadsState {
    val queued = queuedTotal - queuedPaused
    return when {
        processing -> PausedAllDownloadsState.PROCESSING
        paused > 1 || queuedPaused > 0 || (active == 0 && queued > 0) || (paused > 0 && active > 0) ->
            PausedAllDownloadsState.RESUME
        active > 1 || (active > 0 && queued > 0) -> PausedAllDownloadsState.PAUSE
        else -> PausedAllDownloadsState.HIDDEN
    }
}

internal data class QueueMove(val ids: MutableList<Long>, val changed: IntRange)

internal fun queueMove(ids: List<Long>, currentId: Long, targetId: Long): QueueMove? {
    if (currentId == targetId) return null
    val from = ids.indexOf(currentId)
    val to = ids.indexOf(targetId)
    if (from < 0 || to < 0) return null

    val reordered = ids.toMutableList()
    reordered.removeAt(from)
    reordered.add(to, currentId)
    // Only rewrite queue positions between the two moved endpoints.
    return QueueMove(reordered, minOf(from, to)..maxOf(from, to))
}
