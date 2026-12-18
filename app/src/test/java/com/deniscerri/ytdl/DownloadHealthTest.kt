package com.deniscerri.ytdl

import com.deniscerri.ytdl.work.DownloadHealth
import com.deniscerri.ytdl.work.DownloadIssue
import com.deniscerri.ytdl.work.DownloadOutcome
import com.deniscerri.ytdl.work.stalledIds
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class DownloadHealthTest {
    @Test fun retriesAreNotSeparateOutcomes() {
        val health = DownloadHealth().record(false, null, 2)
            .record(false, DownloadIssue.NETWORK, 2)
            .record(false, null, 0)
        assertEquals(33, health.failurePercent)
        assertEquals(1, health.recovered)
        assertEquals(4, health.retries)
        assertEquals(mapOf(DownloadIssue.NETWORK to 1), health.failures)
    }

    @Test fun privateOutcomesNeverEnterTheSample() {
        val empty = DownloadHealth()
        assertNull(empty.failurePercent)
        assertSame(empty, empty.record(true, null, 1))
        assertSame(empty, empty.record(true, DownloadIssue.ACCESS, 0))
        assertEquals(0, empty.record(false, null, 0).failurePercent)
    }

    @Test fun retainsOnlyTheLastHundredOutcomes() {
        var health = DownloadHealth().record(false, DownloadIssue.NETWORK, 2)
        repeat(100) { health = health.record(false, DownloadIssue.FORMAT, 0) }
        assertEquals(100, health.outcomes.size)
        assertEquals(100, health.failurePercent)
        assertEquals(0, health.retries)
        assertEquals(mapOf(DownloadIssue.FORMAT to 100), health.failures)
    }

    @Test fun savedResultsOnlyContainFailureCategoryAndRetryCount() {
        val samples = DownloadHealth().record(false, DownloadIssue.MOVE, 1).record(false, null, 0).outcomes
        val json = Json.encodeToString(samples)
        assertEquals(samples, Json.decodeFromString<List<DownloadOutcome>>(json))
        assertEquals(setOf("failure", "retries"), Json.parseToJsonElement(json).jsonArray.first().jsonObject.keys)
    }

    @Test fun silenceOnlyFlagsActiveDownloadsAtTwoMinutes() {
        val last = mapOf(1L to 1000L, 2L to 1001L, 3L to 0L)
        assertEquals(setOf(1L), stalledIds(setOf(1L, 2L, 4L), last, 121000L))
        assertTrue(stalledIds(setOf(1L), last + (1L to 121000L), 121000L).isEmpty())
    }
}
