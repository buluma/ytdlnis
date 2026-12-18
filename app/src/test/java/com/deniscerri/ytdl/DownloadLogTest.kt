package com.deniscerri.ytdl

import com.deniscerri.ytdl.database.enums.DownloadType
import com.deniscerri.ytdl.database.models.Format
import com.deniscerri.ytdl.database.models.LogItem
import com.deniscerri.ytdl.work.DownloadLog
import com.deniscerri.ytdl.work.DownloadLogging
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DownloadLogTest {
    private val writes = mutableListOf<String>()
    private fun log(mode: DownloadLogging) = DownloadLog(
        mode, LogItem(0, "title", "header\n", Format(), DownloadType.video, 0),
        insert = { writes.add(it.content); 42L },
        update = { line, id, reset -> writes.add("$id/$reset/$line") }
    )

    @Test fun incognitoDoesNotWriteOrReturnALogId() = runBlocking {
        val log = log(DownloadLogging.NONE)
        assertNull(log.start())
        log.progress(this, "progress")
        assertNull(log.failure("error"))
        log.success("output")
        assertTrue(writes.isEmpty())
    }

    @Test fun errorsOnlyWritesBufferedProgressOnFailure() = runBlocking {
        val log = log(DownloadLogging.ERRORS)
        assertNull(log.start())
        log.progress(this, "progress")
        assertTrue(writes.isEmpty())
        assertEquals(42L, log.failure("error"))
        assertEquals(listOf("header\nprogress\nerror\n"), writes)
        log(DownloadLogging.ERRORS).success("output")
        assertEquals(1, writes.size)
    }

    @Test fun fullLoggingReusesTheOriginalRowAndResetsOnSuccess() = runBlocking {
        val log = log(DownloadLogging.ALL)
        assertEquals(42L, log.start())
        kotlinx.coroutines.coroutineScope { log.progress(this, "progress") }
        log.success("output")
        assertEquals(listOf("header\n", "42/false/progress", "42/true/header\noutput"), writes)
    }

    @Test fun fullLoggingAppendsFailureWithoutReplacingProgress() = runBlocking {
        val log = log(DownloadLogging.ALL)
        assertEquals(42L, log.start())
        assertEquals(42L, log.failure("error"))
        assertEquals(listOf("header\n", "42/false/error"), writes)
    }
}
