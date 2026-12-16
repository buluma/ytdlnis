package com.deniscerri.ytdl

import com.deniscerri.ytdl.util.PlaybackBinding
import com.deniscerri.ytdl.util.cachedPreviewUrls
import com.deniscerri.ytdl.util.keepAudioOnStop
import com.deniscerri.ytdl.util.isPlayableMedia
import com.deniscerri.ytdl.util.resumePosition
import com.deniscerri.ytdl.util.miniPlayerSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTest {
    @Test fun failedBindingFallsBackForPendingAndFutureDownloads() {
        val binding = PlaybackBinding()
        val calls = mutableListOf<Boolean>()
        binding.open { calls.add(it) }
        assertTrue(calls.isEmpty())
        binding.failed()
        binding.open { calls.add(it) }
        assertEquals(listOf(false, false), calls)
    }

    @Test fun bindingRunsOnlyTheLatestOpenAndRespectsCancellation() {
        val binding = PlaybackBinding()
        val calls = mutableListOf<Boolean>()
        binding.open { throw AssertionError("Superseded request") }
        binding.open { calls.add(it) }
        binding.connected()
        binding.open { calls.add(it) }
        assertEquals(listOf(true, true), calls)
        binding.disconnected()
        binding.open { throw AssertionError("Cancelled request") }
        binding.cancel()
        binding.failed()
    }

    @Test fun screenOffKeepsAudioOnlyWhenEnabled() {
        assertTrue(keepAudioOnStop(enabled = true, interactive = false, locked = false))
        assertTrue(keepAudioOnStop(enabled = true, interactive = true, locked = true))
        assertFalse(keepAudioOnStop(enabled = false, interactive = false, locked = true))
        assertFalse(keepAudioOnStop(enabled = true, interactive = true, locked = false))
    }

    @Test fun previewUsesFreshStreamPairsAndRefetchesExpiredOrMissingUrls() {
        val streams = "video\naudio\n"
        assertEquals(listOf("video", "audio"), cachedPreviewUrls(streams, 1_000, 4_599))
        assertTrue(cachedPreviewUrls(streams, 1_000, 4_600).isEmpty())
        assertTrue(cachedPreviewUrls("  ", 1_000, 1_001).isEmpty())
    }

    @Test fun resumesOnlyUnfinishedVideos() {
        assertEquals(42_000L, resumePosition(42_000L, 90_000L))
        assertEquals(0L, resumePosition(90_000L, 90_000L))
        assertEquals(0L, resumePosition(91_000L, 90_000L))
        assertEquals(0L, resumePosition(-1L, 90_000L))
        assertEquals(0L, resumePosition(42_000L, -1L))
    }

    @Test fun fitsLandscapeAndPortraitVideosWithinAvailableSpace() {
        assertEquals(192 to 108, miniPlayerSize(192, 300, 16f / 9))
        assertEquals(108 to 192, miniPlayerSize(192, 192, 9f / 16))
        assertEquals(100 to 100, miniPlayerSize(192, 100, 1f))
        assertEquals(192 to 108, miniPlayerSize(192, 300, 0f))
    }

    @Test fun opensAudioAndVideoInPlayer() {
        assertTrue(isPlayableMedia("video/mp4"))
        assertTrue(isPlayableMedia("audio/webm"))
    }

    @Test fun leavesOtherFilesToAndroid() {
        listOf("text/vtt", "image/jpeg", "application/octet-stream", null).forEach {
            assertFalse(isPlayableMedia(it))
        }
    }
}
