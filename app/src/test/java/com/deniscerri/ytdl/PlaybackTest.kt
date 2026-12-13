package com.deniscerri.ytdl

import com.deniscerri.ytdl.util.isPlayableMedia
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTest {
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
