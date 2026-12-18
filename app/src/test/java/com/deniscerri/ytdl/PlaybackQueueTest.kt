package com.deniscerri.ytdl

import com.deniscerri.ytdl.util.PlaybackQueue
import com.deniscerri.ytdl.util.WatchProgress
import com.deniscerri.ytdl.util.recordProgress
import com.deniscerri.ytdl.util.savedVideoProgress
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class PlaybackQueueTest {
    @Test fun nextMovesExistingTrackWithoutDuplicatingOrInterruptingCurrent() {
        val queue = PlaybackQueue().enqueue(listOf("b", "c", "d"), "a", false)
        assertEquals(listOf("a", "b", "c", "d"), queue.paths)
        val next = queue.enqueue(listOf("d", "c", "d", "b"), "b", true)
        assertEquals(listOf("a", "b", "d", "c"), next.paths)
        assertEquals("b", next.selected)
        assertEquals(listOf("b", "d", "c", "a"), queue.enqueue(listOf("d", "c", "d", "a"), "b", true).paths)
    }

    @Test fun idlePlayNextGoesFirstAndAppendPreservesOrder() {
        val queue = PlaybackQueue().enqueue(listOf("b", "c"), null, false)
        assertEquals(listOf("a", "b", "c"), queue.enqueue(listOf("a"), null, true).paths)
        assertEquals(queue, queue.enqueue(listOf("b"), null, false))
    }

    @Test fun reorderRemoveAndRestorePreserveCurrentByPath() {
        val queue = PlaybackQueue(listOf("file 1", "content://item/2", "3"), selected = "3", repeat = 2)
        val moved = queue.move(2, 0).remove("file 1")
        assertEquals(listOf("3", "content://item/2"), moved.paths)
        assertEquals(moved, Json.decodeFromString<PlaybackQueue>(Json.encodeToString(moved)))
        assertEquals("3", moved.selected)
        assertNull(moved.remove("3").selected)
    }

    @Test fun shuffleKeepsCurrentFirstAndRestoresOriginalWithEdits() {
        val queue = PlaybackQueue(listOf("a", "b", "c", "d"), selected = "c")
        val shuffled = queue.toggleShuffle()
        assertEquals("c", shuffled.paths.first())
        assertEquals(queue.paths.toSet(), shuffled.paths.toSet())
        val edited = shuffled.remove("b").enqueue(listOf("e"), "c", true)
        assertEquals("e", edited.paths[1])
        assertEquals(listOf("a", "c", "e", "d"), edited.toggleShuffle().paths)
        assertEquals(edited, Json.decodeFromString<PlaybackQueue>(Json.encodeToString(edited)))
    }

    @Test fun progressIsRecentUniqueAndClearedOnCompletion() {
        val first = WatchProgress("a", 50, 100)
        val second = WatchProgress("b", 20, 100)
        val updated = first.copy(position = 75)
        assertEquals(listOf(updated, second), recordProgress(listOf(second, first), updated))
        assertEquals(listOf(second), recordProgress(listOf(first, second), first.copy(position = 100)))
        assertEquals(listOf(second), recordProgress(listOf(first, second), first.copy(position = 0)))
        assertEquals(75, updated.percent)
    }

    @Test fun olderResumePointsRequireValidDurationAndIncompletePlayback() {
        assertEquals(WatchProgress("a", 1000, 62000), savedVideoProgress("a", 1000, "1:02"))
        assertEquals(3723000L, savedVideoProgress("b", 2000, "01:02:03")?.duration)
        assertNull(savedVideoProgress("c", 60000, "1:00"))
        assertNull(savedVideoProgress("d", 1, "LIVE"))
        assertNull(savedVideoProgress("e", 0, "2:00"))
    }

    @Test fun recentsAreBoundedAndSurviveSerialization() {
        val recent = (1..24).fold(emptyList<WatchProgress>()) { list, id ->
            recordProgress(list, WatchProgress("file $id", 3, 10))
        }
        assertEquals(20, recent.size)
        assertEquals("file 24", recent.first().path)
        assertEquals("file 5", recent.last().path)
        assertEquals(recent, Json.decodeFromString<List<WatchProgress>>(Json.encodeToString(recent)))
    }
}
