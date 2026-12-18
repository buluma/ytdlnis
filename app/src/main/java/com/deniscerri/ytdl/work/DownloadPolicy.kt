package com.deniscerri.ytdl.work

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class DownloadLogging { NONE, ERRORS, ALL }

internal fun downloadLogging(incognito: Boolean, enabled: Boolean) = when {
    incognito -> DownloadLogging.NONE
    enabled -> DownloadLogging.ALL
    else -> DownloadLogging.ERRORS
}

internal const val DOWNLOAD_WINDOW_MS = 6_000L

internal fun downloadDelayMillis(start: Long, now: Long) =
    if (start <= now + DOWNLOAD_WINDOW_MS) 0L else start - now

internal fun availableSlots(limit: Int, running: Int, delayed: Boolean) =
    ((if (delayed) 1 else limit) - running).coerceAtLeast(0)

internal enum class QueueAction { START, WAIT, STOP }

internal fun queueAction(continueAfterPriority: Boolean, remaining: Int, active: Int) = when {
    continueAfterPriority || remaining > 0 -> QueueAction.START
    active > 0 -> QueueAction.WAIT
    else -> QueueAction.STOP
}

internal suspend fun <T> withTokenServer(
    acquire: suspend () -> Unit,
    release: () -> Unit,
    work: suspend () -> T
): T = try {
    // acquireServer increments the owner count before its first suspension.
    acquire()
    work()
} finally {
    release()
}

internal fun CoroutineScope.launchTermination(requeue: suspend () -> Unit, terminate: () -> Unit) = launch {
    withContext(Dispatchers.IO) { requeue() }
    terminate()
}
