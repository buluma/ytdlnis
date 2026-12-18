package com.deniscerri.ytdl.work

import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.database.models.FailureDetails

internal fun DownloadIssue.diagnosticTitle(): Int = when (this) {
    DownloadIssue.NETWORK -> R.string.diagnostic_network_title
    DownloadIssue.ACCESS -> R.string.diagnostic_access_title
    DownloadIssue.RATE_LIMIT -> R.string.diagnostic_rate_limit_title
    DownloadIssue.FORMAT -> R.string.diagnostic_format_title
    DownloadIssue.STORAGE -> R.string.diagnostic_storage_title
    DownloadIssue.PERMISSION -> R.string.diagnostic_permission_title
    DownloadIssue.UNAVAILABLE -> R.string.diagnostic_unavailable_title
    DownloadIssue.PROCESSING -> R.string.diagnostic_processing_title
    DownloadIssue.STALE -> R.string.diagnostic_stale_title
    DownloadIssue.MOVE -> R.string.diagnostic_move_title
    DownloadIssue.UNKNOWN -> R.string.diagnostic_unknown_title
    DownloadIssue.REGION -> R.string.diagnostic_region_title
    DownloadIssue.DRM -> R.string.diagnostic_drm_title
    DownloadIssue.VERIFICATION -> R.string.diagnostic_verification_title
    DownloadIssue.EXTRACTION -> R.string.diagnostic_extraction_title
    DownloadIssue.TOOLS -> R.string.diagnostic_tools_title
    DownloadIssue.CERTIFICATE -> R.string.diagnostic_certificate_title
    DownloadIssue.UNSUPPORTED -> R.string.diagnostic_unsupported_title
}

// Classify the final failure separately from the automatic recovery policy.
internal fun diagnoseFailure(message: String): DownloadIssue {
    val error = message.lowercase()
    fun has(vararg terms: String) = terms.any { it in error }
    val issue = downloadIssue(message)
    return when {
        has("could not move the downloaded file to") -> DownloadIssue.MOVE
        issue in listOf(DownloadIssue.STORAGE, DownloadIssue.PERMISSION, DownloadIssue.RATE_LIMIT) -> issue
        has("certificate_verify_failed", "certificate verify failed", "sslcertverificationerror") -> DownloadIssue.CERTIFICATE
        has("not available in your country", "not available in your region", "geo-restricted", "georestrictederror") -> DownloadIssue.REGION
        has("drm protected", "drm-protected", "protected by drm") -> DownloadIssue.DRM
        has("not a bot", "confirm you're human", "captcha") -> DownloadIssue.VERIFICATION
        has("ffprobe and ffmpeg not found", "ffmpeg not found", "ffprobe not found", "ffmpeg is not installed") -> DownloadIssue.TOOLS
        has("unsupported url") -> DownloadIssue.UNSUPPORTED
        issue != DownloadIssue.UNKNOWN -> issue
        has("unable to extract", "failed to extract", "signature extraction failed", "nsig extraction failed") -> DownloadIssue.EXTRACTION
        else -> DownloadIssue.UNKNOWN
    }
}

internal fun diagnoseLog(log: String): DownloadIssue {
    val lastError = log.lineSequence().map { it.trim() }.lastOrNull {
        it.startsWith("ERROR:", ignoreCase = true) || it.startsWith("Could not move the downloaded file to") ||
            it.startsWith("JSONDecodeError:")
    }
    return lastError?.let(::diagnoseFailure) ?: DownloadIssue.UNKNOWN
}

internal fun failureDetails(incognito: Boolean, issue: DownloadIssue, retries: Int): FailureDetails? =
    if (incognito) null else FailureDetails(issue.name, retries)

internal fun resolveDiagnosis(incognito: Boolean, details: FailureDetails?, log: () -> String?): DownloadIssue {
    if (incognito) return DownloadIssue.UNKNOWN
    val saved = DownloadIssue.entries.firstOrNull { it.name == details?.category }
    if (saved != null && saved != DownloadIssue.UNKNOWN) return saved
    return diagnoseLog(log().orEmpty())
}
