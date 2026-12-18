package com.deniscerri.ytdl.work

import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.core.models.ExecuteException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

@Serializable
internal enum class DownloadIssue {
    NETWORK, ACCESS, RATE_LIMIT, FORMAT, STORAGE, PERMISSION, UNAVAILABLE, PROCESSING, STALE, MOVE, UNKNOWN,
    REGION, DRM, VERIFICATION, EXTRACTION, TOOLS, CERTIFICATE, UNSUPPORTED
}

internal fun DownloadIssue.guidance(): Int? = when (this) {
    DownloadIssue.NETWORK -> R.string.download_error_network
    DownloadIssue.ACCESS -> R.string.download_error_access
    DownloadIssue.RATE_LIMIT -> R.string.download_error_rate_limit
    DownloadIssue.FORMAT -> R.string.download_error_format
    DownloadIssue.STORAGE -> R.string.download_error_storage
    DownloadIssue.PERMISSION -> R.string.download_error_permission
    DownloadIssue.UNAVAILABLE -> R.string.download_error_unavailable
    DownloadIssue.PROCESSING -> R.string.download_error_processing
    DownloadIssue.STALE -> R.string.download_error_stale
    DownloadIssue.MOVE -> R.string.health_move
    DownloadIssue.REGION -> R.string.download_error_region
    DownloadIssue.DRM -> R.string.download_error_drm
    DownloadIssue.VERIFICATION -> R.string.download_error_verification
    DownloadIssue.EXTRACTION -> R.string.download_error_extraction
    DownloadIssue.TOOLS -> R.string.download_error_tools
    DownloadIssue.CERTIFICATE -> R.string.download_error_certificate
    DownloadIssue.UNSUPPORTED -> R.string.download_error_unsupported
    DownloadIssue.UNKNOWN -> null
}

internal fun downloadIssue(message: String, cached: Boolean = false): DownloadIssue {
    val error = message.lowercase()
    fun has(vararg patterns: String) = patterns.any { it in error }
    return when {
        has("no space left", "disk quota exceeded") -> DownloadIssue.STORAGE
        has("permission denied", "read-only file system") -> DownloadIssue.PERMISSION
        has("postprocessing:", "post-processing:", "conversion failed") -> DownloadIssue.PROCESSING
        has("http error 429", "too many requests", "rate limit") -> DownloadIssue.RATE_LIMIT
        has("private video", "sign in", "login required", "members-only", "http error 401") -> DownloadIssue.ACCESS
        has("requested format is not available", "no video formats found") -> DownloadIssue.FORMAT
        has("video unavailable", "video has been removed", "http error 404", "unsupported url") -> DownloadIssue.UNAVAILABLE
        has("jsondecodeerror", "url has expired", "http error 410") -> DownloadIssue.STALE
        has("http error 403") -> if (cached) DownloadIssue.STALE else DownloadIssue.ACCESS
        has("timed out", "connection reset", "connection aborted", "network is unreachable",
            "temporary failure in name resolution", "remote end closed connection", "http error 408",
            "http error 500", "http error 502", "http error 503", "http error 504") -> DownloadIssue.NETWORK
        else -> DownloadIssue.UNKNOWN
    }
}

internal suspend fun <T> recoverDownload(
    enabled: Boolean,
    cached: Boolean,
    active: () -> Boolean,
    waitForRetry: suspend (Int, Boolean) -> Unit,
    execute: (Boolean) -> T
): T {
    var retries = 0
    var bypassCache = false
    while (true) {
        try {
            return execute(bypassCache)
        } catch (failure: ExecuteException) {
            if (!enabled || retries >= 2) throw failure
            val usingCache = cached && !bypassCache
            val issue = downloadIssue(failure.message.orEmpty(), usingCache)
            val refresh = usingCache && issue == DownloadIssue.STALE
            if (!refresh && issue != DownloadIssue.NETWORK) throw failure
            if (!active()) throw CancellationException("Download stopped")
            waitForRetry(if (retries == 0) 5 else 15, refresh)
            if (!active()) throw CancellationException("Download stopped")
            bypassCache = bypassCache || refresh
            retries++
        }
    }
}

// RuntimeManager merges stderr into the progress stream, so a failed process can have empty stderr.
internal class DownloadErrorOutput {
    private var lastError: String? = null

    fun accept(line: String) {
        if (line.startsWith("ERROR:", ignoreCase = true) || line.contains("JSONDecodeError:")) {
            lastError = line.takeLast(2048)
        }
    }

    fun failure(cause: ExecuteException): ExecuteException {
        val error = lastError ?: return cause
        return if (cause.message.isNullOrBlank()) ExecuteException(error, cause) else cause
    }
}
