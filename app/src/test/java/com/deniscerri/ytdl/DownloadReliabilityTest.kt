package com.deniscerri.ytdl

import com.deniscerri.ytdl.work.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class DownloadReliabilityTest {
    @Test fun incognitoNeverStoresLogsEvenOnFailure() {
        for (enabled in listOf(false, true)) {
            assertEquals(DownloadLogging.NONE, downloadLogging(true, enabled))
        }
        assertEquals(DownloadLogging.ERRORS, downloadLogging(false, false))
        assertEquals(DownloadLogging.ALL, downloadLogging(false, true))
    }

    @Test fun scheduledStartsOutsideWorkerWindowKeepTheirDelay() {
        for (delay in listOf(6001L, 30000L, 60000L, 60001L)) {
            assertEquals(delay, downloadDelayMillis(100000L + delay, 100000L))
        }
        assertEquals(0L, downloadDelayMillis(106000L, 100000L))
        assertEquals(0L, downloadDelayMillis(0L, 100000L))
        assertEquals(0L, downloadDelayMillis(99999L, 100000L))
    }

    @Test fun lowerLimitWaitsForRunningDownloads() {
        assertEquals(0, availableSlots(2, 3, false))
        assertEquals(0, availableSlots(4, 2, true))
        assertEquals(1, availableSlots(4, 0, true))
        assertEquals(2, availableSlots(4, 2, false))
    }

    @Test fun singleResumeWaitsWithoutStartingOtherItems() {
        assertEquals(QueueAction.START, queueAction(false, 1, 0))
        assertEquals(QueueAction.WAIT, queueAction(false, 0, 1))
        assertEquals(QueueAction.STOP, queueAction(false, 0, 0))
        assertEquals(QueueAction.START, queueAction(true, 0, 1))
    }

    @Test fun serverReleasedOnSuccessRetryAndFailure() = runBlocking {
        val events = mutableListOf<String>()
        for (result in listOf("success", "retry", "failure")) {
            events.clear()
            val outcome = runCatching {
                withTokenServer({ events.add("acquire") }, { events.add("release") }) {
                    events.add(result)
                    if (result == "failure") error(result)
                    result
                }
            }
            assertEquals(result, outcome.getOrNull() ?: outcome.exceptionOrNull()?.message)
            assertEquals(listOf("acquire", result, "release"), events)
        }
    }

    @Test fun startupFailureReleasesCountWithoutRunningWork() = runBlocking {
        var owners = 0
        val outcome = runCatching {
            withTokenServer({
                owners++
                error("startup")
            }, { owners-- }) { error("unexpected work") }
        }
        assertEquals("startup", outcome.exceptionOrNull()?.message)
        assertEquals(0, owners)
    }

    @Test fun cancelledWorkerReleasesServer() = runBlocking {
        var releases = 0
        val worker = launch {
            withTokenServer({}, { releases++ }) { kotlinx.coroutines.awaitCancellation() }
        }
        yield()
        worker.cancelAndJoin()
        assertEquals(1, releases)
    }

    @Test fun terminationReturnsControlWhileRequeueIsPending() = runBlocking {
        val caller = Thread.currentThread()
        val requeued = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Thread>()
        var exitThread: Thread? = null
        val job = launchTermination({
            started.complete(Thread.currentThread())
            requeued.await()
        }) { exitThread = Thread.currentThread() }
        try {
            assertNotSame(caller, kotlinx.coroutines.withTimeout(5000) { started.await() })
            assertNull(exitThread)
        } finally {
            requeued.complete(Unit)
        }
        job.join()
        assertSame(caller, exitThread)
    }
}
