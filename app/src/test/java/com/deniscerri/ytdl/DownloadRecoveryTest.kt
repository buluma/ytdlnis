package com.deniscerri.ytdl

import com.deniscerri.ytdl.core.models.ExecuteException
import com.deniscerri.ytdl.work.DownloadErrorOutput
import com.deniscerri.ytdl.work.DownloadIssue
import com.deniscerri.ytdl.work.downloadIssue
import com.deniscerri.ytdl.work.recoverDownload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DownloadRecoveryTest {
    @Test fun networkFailureBacksOffThenSucceeds() = runBlocking {
        val waits = mutableListOf<Int>()
        var attempts = 0
        val result = recoverDownload(true, false, { true }, { seconds, _ -> waits.add(seconds) }) {
            if (++attempts == 1) throw ExecuteException("ERROR: [Errno 104] Connection reset by peer")
            if (attempts == 2) throw ExecuteException("HTTP Error 503: Service Unavailable")
            "finished"
        }
        assertEquals("finished", result)
        assertEquals(listOf(5, 15), waits)
    }

    @Test fun exhaustedRetriesKeepLastError() = runBlocking {
        var attempts = 0
        val error = runCatching {
            recoverDownload(true, false, { true }, { _, _ -> }) {
                throw ExecuteException("read timed out, attempt ${++attempts}")
            }
        }.exceptionOrNull()
        assertEquals("read timed out, attempt 3", error?.message)
    }

    @Test fun staleCacheRefreshesOnlyOnce() = runBlocking {
        for (message in listOf("HTTP Error 403: Forbidden", "HTTP Error 410: Gone", "JSONDecodeError", "URL has expired")) {
            val refreshes = mutableListOf<Boolean>()
            val error = runCatching {
                recoverDownload(true, true, { true }, { _, refresh -> assertTrue(refresh) }) { refresh ->
                    refreshes.add(refresh)
                    throw ExecuteException(message)
                }
            }.exceptionOrNull()
            assertEquals(message, error?.message)
            assertEquals(listOf(false, true), refreshes)
        }
    }

    @Test fun refreshedRequestStaysFreshAfterTimeout() = runBlocking {
        val attempts = mutableListOf<Boolean>()
        recoverDownload(true, true, { true }, { _, _ -> }) { refresh ->
            attempts.add(refresh)
            when (attempts.size) {
                1 -> throw ExecuteException("HTTP Error 403")
                2 -> throw ExecuteException("Connection timed out")
            }
        }
        assertEquals(listOf(false, true, true), attempts)
    }

    @Test fun permanentErrorsProvideGuidanceWithoutRetrying() = runBlocking {
        for ((message, issue) in mapOf(
            "HTTP Error 403: Forbidden" to DownloadIssue.ACCESS,
            "HTTP Error 429: Too Many Requests" to DownloadIssue.RATE_LIMIT,
            "Private video. Sign in to confirm" to DownloadIssue.ACCESS,
            "Requested format is not available" to DownloadIssue.FORMAT,
            "No space left on device" to DownloadIssue.STORAGE,
            "Permission denied" to DownloadIssue.PERMISSION,
            "Video unavailable" to DownloadIssue.UNAVAILABLE,
            "Postprocessing: conversion failed" to DownloadIssue.PROCESSING,
            "Unrecognized error" to DownloadIssue.UNKNOWN
        )) {
            assertEquals(message, issue, downloadIssue(message))
            val error = runCatching {
                recoverDownload(true, false, { true }, { _, _ -> fail("unexpected retry") }) {
                    throw ExecuteException(message)
                }
            }.exceptionOrNull()
            assertEquals(message, error?.message)
        }
    }

    @Test fun pausedDuringBackoffDoesNotRestart() = runBlocking {
        var active = true
        var attempts = 0
        val error = runCatching {
            recoverDownload(true, false, { active }, { _, _ -> active = false }) {
                attempts++
                throw ExecuteException("HTTP Error 502")
            }
        }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertEquals(1, attempts)
    }

    @Test fun mergedOutputUsesFinalErrorAndIgnoresProgress() {
        val output = DownloadErrorOutput()
        output.accept("WARNING: HTTP Error 503")
        output.accept("[download] 20%")
        val blank = ExecuteException("")
        assertSame(blank, output.failure(blank))
        output.accept("ERROR: Connection timed out")
        output.accept("ERROR: HTTP Error 429: Too Many Requests")
        output.accept("[download] Finished")
        assertEquals(DownloadIssue.RATE_LIMIT, downloadIssue(output.failure(blank).message!!))
        val direct = ExecuteException("No space left on device")
        assertSame(direct, output.failure(direct))
    }

    @Test fun cachedPrivateVideoDoesNotRefreshCredentials() = runBlocking {
        val failure = ExecuteException("HTTP Error 403: Private video. Sign in")
        val error = runCatching {
            recoverDownload(true, true, { true }, { _, _ -> fail() }) { throw failure }
        }.exceptionOrNull()
        assertSame(failure, error)
    }

    @Test fun disabledRecoveryAndCancellationNeverReplay() = runBlocking {
        for (failure in listOf(ExecuteException("Connection timed out"), CancellationException("Connection timed out"))) {
            val error = runCatching {
                recoverDownload(failure is CancellationException, true, { true }, { _, _ -> fail() }) { throw failure }
            }.exceptionOrNull()
            assertSame(failure, error)
        }
    }
}
