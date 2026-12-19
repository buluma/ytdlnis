package com.deniscerri.ytdl

import com.deniscerri.ytdl.core.models.YTDLRequest
import com.deniscerri.ytdl.util.extractors.ytdlp.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.StringJoiner

class YtdlpCommandTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun preservesMetadataRegexAndEscapesQuotesOnlyInArguments() {
        val command = StringJoiner(" ")
        command.addOption("--newline")
        command.addOption("--replace-in-metadata", "artist", """\s+\d+""", "")
        command.addOption("-o", "a \"title\"")
        assertEquals("""--newline --replace-in-metadata "artist" "\s+\d+" "" -o "a \"title\""""", command.toString())
    }

    @Test fun historyExpandsBothConfigSpellingsWithoutChangingTheRequest() {
        val config = temp.newFile("test options.txt").apply { writeText("-f \"137+140\"") }
        val request = YTDLRequest("https://example.org/watch")
            .addOption("--config-locations", config.path).addOption("--config", config.path)
            .addOption("--newline")
        val before = request.buildCommand()
        assertEquals("""-f "137+140" -f "137+140" --newline "https://example.org/watch"""", request.commandText())
        assertEquals(before, request.buildCommand())
    }

    @Test fun singleCutStripsTheLabelAndDoesNotRequestMerging() {
        val command = StringJoiner(" ")
        assertEquals("song", command.addSections("1-5 intro;", "song", forceKeyframes = false, merge = true))
        assertEquals("""--download-sections "*1-5"""", command.toString())
    }

    @Test fun multipleCutsRetainOrderAndDoNotRepeatKeyframeFlag() {
        val command = StringJoiner(" ")
        command.addOption("--force-keyframes-at-cuts")
        val filename = command.addSections("0-3;;10-12;", "clip", forceKeyframes = true, merge = true)
        assertEquals("%(autonumber)d. clip [%(section_start>%H∶%M∶%S)s]", filename)
        assertEquals("""--force-keyframes-at-cuts --download-sections "*0-3" --download-sections "*10-12" --use-postprocessor "SectionMerge:when=post_process;count=2"""", command.toString())
    }

    @Test fun cropUsesReferenceDimensionsAndKeepsTheSelectedEncoder() {
        val args = copyStreamArgs("5:6:100:80:320:240", "vp9", true, "webm")
        assertEquals("-c:v libvpx-vp9 -vf crop=(100/320)*iw:(80/240)*ih:(5/320)*iw:(6/240)*ih -an", args)
        assertEquals("-c copy -an", copyStreamArgs("", "", true, "mp4"))
        assertEquals("", copyStreamArgs("", "", true, "gif"))
        assertEquals("", copyStreamArgs("malformed", "", false, "mp4"))
    }
}
