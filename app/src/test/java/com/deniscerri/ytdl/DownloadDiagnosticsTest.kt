package com.deniscerri.ytdl

import com.deniscerri.ytdl.work.DownloadIssue
import com.deniscerri.ytdl.work.diagnoseFailure
import com.deniscerri.ytdl.work.diagnoseLog
import com.deniscerri.ytdl.work.downloadIssue
import com.deniscerri.ytdl.work.failureDetails
import com.deniscerri.ytdl.work.resolveDiagnosis
import org.junit.Assert.*
import org.junit.Test

class DownloadDiagnosticsTest {
    @Test fun identifiesSpecificSiteAndToolFailures() {
        for ((message, reason) in mapOf(
            "Video unavailable. This video is not available in your country" to "REGION",
            "ERROR: This video is DRM protected" to "DRM",
            "Sign in to confirm you’re not a bot" to "VERIFICATION",
            "ERROR: Unable to extract uploader id" to "EXTRACTION",
            "ERROR: Postprocessing: ffprobe and ffmpeg not found" to "TOOLS",
            "SSL: CERTIFICATE_VERIFY_FAILED" to "CERTIFICATE",
            "ERROR: Could not move the downloaded file to /storage/example" to "MOVE",
            "ERROR: [Errno 28] No space left on device" to "STORAGE",
            "ERROR: [Errno 13] Permission denied" to "PERMISSION",
            "ERROR: Unsupported URL" to "UNSUPPORTED"
        )) assertEquals(message, reason, diagnoseFailure(message).name)
    }

    @Test fun rootCauseWinsOverGenericExtractorText() {
        assertEquals(DownloadIssue.NETWORK, diagnoseFailure("Unable to extract data: Connection timed out"))
        assertEquals(DownloadIssue.RATE_LIMIT, diagnoseFailure("Unable to extract: HTTP Error 429"))
        assertEquals(DownloadIssue.FORMAT, diagnoseFailure("Requested format is not available"))
        assertEquals(DownloadIssue.UNKNOWN, diagnoseFailure("unexpected failure"))
    }

    @Test fun legacyLogUsesLastErrorAndIgnoresUserContentAndProgress() {
        val header = "Title: Private video\nURL: https://example.org\nCommand:\n--output 'permission denied'\n\n"
        assertEquals(DownloadIssue.UNKNOWN, diagnoseLog(header + "WARNING: HTTP Error 403"))
        val log = header + "ERROR: HTTP Error 503\nERROR: Requested format is not available\n[download] 100%"
        assertEquals(DownloadIssue.FORMAT, diagnoseLog(log))
        assertEquals(DownloadIssue.UNKNOWN, diagnoseLog(log + "\nERROR: unrecognized failure"))
        assertEquals(DownloadIssue.MOVE, diagnoseLog(header + "Could not move the downloaded file to /storage/example"))
    }

    @Test fun savedDiagnosisSurvivesLogDeletionAndOverridesOldLogEntries() {
        val details = requireNotNull(failureDetails(false, DownloadIssue.FORMAT, 2))
        assertEquals(2, details.retries)
        assertEquals(DownloadIssue.FORMAT, resolveDiagnosis(false, details) { null })
        assertEquals(DownloadIssue.FORMAT, resolveDiagnosis(false, details) { "ERROR: Private video" })
        assertEquals(DownloadIssue.ACCESS, resolveDiagnosis(false, null) { "ERROR: Private video" })
        assertEquals(DownloadIssue.UNKNOWN, resolveDiagnosis(false, null) { null })
    }

    @Test fun incognitoDoesNotStoreOrReadDiagnostics() {
        assertNull(failureDetails(true, DownloadIssue.ACCESS, 2))
        val old = failureDetails(false, DownloadIssue.NETWORK, 1)
        assertEquals(DownloadIssue.UNKNOWN, resolveDiagnosis(true, old) { error("Private log accessed") })
    }

    @Test fun diagnosticHintsDoNotBroadenRetryPolicy() {
        val message = "ERROR: Unable to extract player response"
        assertEquals(DownloadIssue.UNKNOWN, downloadIssue(message))
        assertEquals("EXTRACTION", diagnoseFailure(message).name)
    }
}
