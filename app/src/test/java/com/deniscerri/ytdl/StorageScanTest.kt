package com.deniscerri.ytdl

import com.deniscerri.ytdl.util.StorageScan
import com.deniscerri.ytdl.util.StorageScan.Kind
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StorageScanTest {
    @get:Rule val temp = TemporaryFolder()
    private val media by lazy { File(temp.root, "Video").canonicalFile.apply { mkdirs() } }
    private val cache by lazy { File(temp.root, "cache").canonicalFile.apply { mkdirs() } }
    private fun file(path: String, data: String = "video") = File(temp.root, path).canonicalFile.apply {
        requireNotNull(parentFile).mkdirs()
        writeText(data)
    }

    private fun scanner(history: Set<File> = emptySet(), protected: Set<Long> = emptySet()) =
        StorageScan(listOf(media, File(media, "nested")), history, cache, protected) { it.extension == "mp4" }

    @Test fun verifiesDuplicatesByContentPreferringTheHistoryCopy() = runBlocking {
        val original = file("Video/recorded.mp4")
        val copy = file("Video/nested/copy.mp4")
        val other = file("Video/other.mp4", "equal")
        file("Video/notes.txt")
        val result = scanner(setOf(original)).scan()
        assertEquals(15L, result.files.sumOf { it.bytes })
        assertEquals(original, result.files.single { it.kind == Kind.DOWNLOAD }.file)
        val duplicate = result.files.single { it.kind == Kind.DUPLICATE }
        assertEquals(copy, duplicate.file)
        assertEquals(original, duplicate.keep)
        assertEquals(other, result.files.single { it.kind == Kind.UNTRACKED }.file)
        assertTrue(copy.exists())
    }

    @Test fun separatesPartialFilesFromRecoverableMediaAndProtectsQueue() = runBlocking {
        file("Video/out.mp4.part")
        file("cache/dl/1/audio.part-Frag2")
        file("cache/dl/2/resume.part")
        file("cache/dl/3/complete.mp4")
        file("cache/dl/4/state.ytdl")
        file("cache/cookies.txt")
        val result = scanner(protected = setOf(2, 4)).scan()
        assertEquals(2, result.files.count { it.kind == Kind.INCOMPLETE })
        assertEquals(2, result.files.count { it.kind == Kind.PROTECTED })
        assertEquals(1, result.files.count { it.kind == Kind.RECOVERABLE })
        assertEquals(5, result.files.size)
    }

    @Test fun cleanupOnlyDeletesReviewedUnchangedCacheFiles() = runBlocking {
        val first = file("cache/infojsons/1video.info.json")
        val changed = file("cache/yt-dlp/data.json")
        val scan = scanner()
        val reviewed = scan.scan().files.filter { it.kind == Kind.CACHE }
        val later = file("cache/yt-dlp/other.json")
        changed.appendText("changed")
        assertEquals(1, reviewed.count { scan.remove(it) })
        assertFalse(first.exists())
        assertTrue(changed.exists() && later.exists())
    }

    @Test fun rechecksQueueAndDuplicateBeforeDeleting() = runBlocking {
        val original = file("Video/a.mp4")
        val copy = file("Video/b.mp4")
        val partial = file("cache/dl/7/a.part")
        val scan = scanner(setOf(original))
        val rows = scan.scan().files
        original.writeText("other")
        assertFalse(scan.remove(rows.single { it.kind == Kind.DUPLICATE }))
        assertFalse(scanner(protected = setOf(7)).remove(rows.single { it.kind == Kind.INCOMPLETE }))
        assertTrue(copy.exists() && partial.exists())
    }

    @Test fun deletesOnlyTheVerifiedExtraCopy() = runBlocking {
        val original = file("Video/keep.mp4")
        val extra = file("Video/copy.mp4")
        val scan = scanner(setOf(original))
        val entry = scan.scan().files.single { it.kind == Kind.DUPLICATE }
        assertTrue(scan.remove(entry))
        assertFalse(extra.exists())
        assertEquals("video", original.readText())
        assertFalse(scan.remove(entry))
    }

    @Test fun protectsDirectPartialsAndMediaFromFailedTransfers() = runBlocking {
        val direct = file("Video/movie.mp4.part")
        val recovered = file("cache/dl/15/movie.mp4")
        val scan = scanner()
        val files = scan.scan().files
        assertEquals(2, files.size)
        files.forEach { assertFalse(scan.remove(it)) }
        assertTrue(direct.exists() && recovered.exists())
    }

    @Test fun historyReferencesProtectCacheFilesEvenAfterScan() = runBlocking {
        val partial = file("cache/dl/8/movie.part")
        val metadata = file("cache/infojsons/8.info.json")
        val reviewed = scanner().scan().files
        assertEquals(2, reviewed.size)
        val fresh = scanner(setOf(partial, metadata))
        reviewed.forEach { assertFalse(fresh.remove(it)) }
        assertTrue(partial.exists() && metadata.exists())
    }

    @Test fun busyDownloadAndPlaybackReferencesBlockRemoval() = runBlocking {
        val file = file("Video/a.mp4")
        val scan = scanner()
        val entry = scan.scan().files.single()
        assertFalse(scan.remove(entry) { false })
        val queued = StorageScan(listOf(media), emptySet(), cache, emptySet(), setOf(file)) { true }
        assertFalse(queued.remove(entry))
        assertTrue(file.exists())
    }

    @Test fun ignoresLinksAndPreservesUnknownFiles() = runBlocking {
        val outside = file("outside.txt")
        Files.createSymbolicLink(File(media, "link.mp4").toPath(), outside.toPath())
        Files.createSymbolicLink(File(cache, "yt-dlp").toPath(), outside.toPath())
        file("cache/dl/other.txt")
        val tracked = file("Video/known.mp4")
        val scan = scanner(setOf(tracked))
        val result = scan.scan()
        assertEquals(listOf(tracked), result.files.map { it.file })
        assertFalse(scan.remove(result.files.single()))
        assertTrue(outside.exists())
        Files.delete(File(cache, "yt-dlp").toPath())
    }
}
