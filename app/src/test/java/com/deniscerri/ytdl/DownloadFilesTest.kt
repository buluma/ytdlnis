package com.deniscerri.ytdl

import com.deniscerri.ytdl.work.directDownloadPaths
import com.deniscerri.ytdl.work.downloadFiles
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadFilesTest {
    @get:Rule val cache = TemporaryFolder()
    private val sidecars = listOf("jpg", "vtt", "description", "txt")

    @Test fun directOutputsIncludeChaptersAndMovedFilesOnce() {
        val output = """
            [download] Destination: /storage/partial.mp4
            [MoveFiles] Moving file "tmp" to "/storage/final file.mp4"
            '/storage/caf\u00e9.mp4'
            [SplitChapters] Chapter 1; Destination: "/storage/part one.mp4"
            '/storage/caf\u00e9.mp4'
        """.trimIndent()
        assertEquals(listOf("/storage/café.mp4", "/storage/part one.mp4", "/storage/final file.mp4"),
            directDownloadPaths(output))
    }

    @Test fun mediaIsSortedDeduplicatedAndTakesPrecedenceOverCachedCopies() {
        val early = cache.newFile("first.mp4").apply { writeText("media") }
        val late = cache.newFile("last.mp4")
        assertTrue(early.setLastModified(late.lastModified() - 10000))
        val files = downloadFiles(listOf(late.path, "cover.jpg", early.path, late.path, "sub.vtt"), cache.root, sidecars)
        assertEquals(listOf(early.path, late.path), files.paths)
        assertFalse(files.moveFailed)
    }

    @Test fun onlyNonemptyMediaLeftInCacheIndicatesMoveFailure() {
        for (name in listOf("config1.txt", "rList", "clip.part-Frag5", "clip.live_chat", "clip.ytdl", "clip.description", "clip.jpg")) {
            cache.newFile(name).writeText("data")
        }
        val media = cache.newFolder("chapter").resolve("clip.mp4").apply { createNewFile() }
        assertFalse(downloadFiles(emptyList(), cache.root, sidecars).moveFailed)
        media.writeText("data")
        assertTrue(downloadFiles(listOf("clip.vtt"), cache.root, sidecars).moveFailed)
    }
}
