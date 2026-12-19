package com.deniscerri.ytdl

import com.deniscerri.ytdl.database.enums.DownloadType
import com.deniscerri.ytdl.database.models.CommandTemplate
import com.deniscerri.ytdl.database.models.Format
import com.deniscerri.ytdl.database.viewmodel.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadItemFactoryTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun autoTypeUsesAudioHintsOnlyWhenNoExplicitTypeIsSet() {
        for (url in listOf("https://music.example", "https://soundcloud.com", "https://example/audio")) {
            assertEquals(DownloadType.audio, resolveDownloadType(DownloadType.auto, url))
            assertEquals(DownloadType.video, resolveDownloadType(DownloadType.video, url))
            assertEquals(DownloadType.command, resolveDownloadType(DownloadType.command, url))
        }
        assertEquals(DownloadType.video, resolveDownloadType(DownloadType.auto, "https://example.org"))
    }

    @Test fun subfoldersHaveStableOrderAndOnlySupplyAFilenameWhenEnabled() {
        assertEquals("", subdirectoryTemplate("", emptySet()))
        assertEquals("./%(fldr_website|)s/%(playlist|)s/%(media_type|)s/%(title)s [%(id)s].%(ext)s",
            subdirectoryTemplate("", linkedSetOf("playlist", "website", "media_type")))
        assertEquals("./%(playlist|)s/track", subdirectoryTemplate("track", setOf("playlist")))
    }

    @Test fun historyUsesFirstOriginalFolderOnlyIfItStillExists() {
        val folder = temp.newFolder("album")
        val paths = listOf(folder.resolve("track.mp3").path, temp.root.resolve("cover.jpg").path)
        assertEquals(folder.path, historyFolder(paths, "fallback"))
        assertTrue(folder.delete())
        assertEquals("fallback", historyFolder(paths, "fallback"))
    }

    @Test fun preferredAudioRequiresAllTracksAndPreservesGroupOrder() {
        val formats = listOf(Format(format_id = "251"), Format(format_id = "140"))
        assertEquals(listOf("251", "140"), preferredAudioIds(formats, "251+140"))
        assertTrue(preferredAudioIds(formats, "140+999").isEmpty())
        assertEquals(listOf("140"), preferredAudioIds(formats, "251,140"))
        assertTrue(preferredAudioIds(formats, "").isEmpty())
    }

    @Test fun extraCommandsMatchAnyPatternAndPreserveTemplateOrder() {
        fun template(text: String, vararg patterns: String) =
            CommandTemplate(1, "", text, true, true, true, false, urlRegex = patterns.toMutableList())
        val templates = listOf(template("--first"), template("--skip", "music"), template("--last", "audio", "video"))
        assertEquals("--first --last", matchingCommands(templates, "https://example/video"))
        assertEquals("--first", matchingCommands(templates, "https://example"))
    }
}
