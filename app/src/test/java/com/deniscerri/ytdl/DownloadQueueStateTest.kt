package com.deniscerri.ytdl

import com.deniscerri.ytdl.database.viewmodel.DownloadViewModel.PausedAllDownloadsState.*
import com.deniscerri.ytdl.database.viewmodel.queueControlState
import com.deniscerri.ytdl.database.viewmodel.queueMove
import org.junit.Assert.*
import org.junit.Test

class DownloadQueueStateTest {
    @Test fun movesInBothDirectionsOnlyRewriteAffectedRows() {
        val ids = listOf(7L, 4L, 8L, 1L, 2L)
        val down = requireNotNull(queueMove(ids, 4, 1))
        assertEquals(listOf(7L, 8L, 1L, 4L, 2L), down.ids)
        assertEquals(1..3, down.changed)
        val up = requireNotNull(queueMove(down.ids, 4, 8))
        assertEquals(ids, up.ids)
        assertEquals(1..3, up.changed)
        assertEquals(listOf(7L, 4L, 8L, 1L, 2L), ids)
    }

    @Test fun unchangedOrStaleQueuePositionsDoNotTriggerWrites() {
        val ids = listOf(1L, 2L)
        assertNull(queueMove(ids, 1, 1))
        assertNull(queueMove(ids, 3, 1))
        assertNull(queueMove(ids, 1, 3))
    }

    @Test fun emptyAndSingleDownloadsHideBulkControls() {
        assertEquals(HIDDEN, queueControlState(0, 0, 0, 0, false))
        assertEquals(HIDDEN, queueControlState(1, 0, 0, 0, false))
        assertEquals(HIDDEN, queueControlState(0, 0, 1, 0, false))
    }

    @Test fun pausedAndQueuedItemsTakePrecedenceOverBulkPause() {
        assertEquals(PAUSE, queueControlState(2, 0, 0, 0, false))
        assertEquals(PAUSE, queueControlState(1, 1, 0, 0, false))
        assertEquals(RESUME, queueControlState(2, 1, 0, 1, false))
        assertEquals(RESUME, queueControlState(1, 0, 1, 0, false))
        assertEquals(RESUME, queueControlState(0, 2, 0, 0, false))
        assertEquals(RESUME, queueControlState(0, 0, 2, 0, false))
        assertEquals(PROCESSING, queueControlState(2, 1, 0, 1, true))
    }
}
