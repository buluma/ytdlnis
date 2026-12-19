package com.deniscerri.ytdl

import com.deniscerri.ytdl.database.models.Format
import com.deniscerri.ytdl.ui.downloadcard.*
import org.junit.Assert.*
import org.junit.Test

class DownloadCardTest {
    @Test fun sponsorBlockChecksOnlyFiltersSharedByAllItemsInDisplayOrder() {
        val values = arrayOf("intro", "sponsor", "outro")
        val first = listOf("outro", "intro", "unknown")
        assertEquals(listOf(true, false, true), checkedSponsorFilters(values, listOf(first)))
        assertEquals(listOf(false, false, true), checkedSponsorFilters(values, listOf(first, listOf("outro"))))
        assertEquals(listOf(false, false, false), checkedSponsorFilters(values, listOf(first, emptyList())))
    }

    @Test fun mixedSelectionsLeaveTheOptionBlank() {
        assertEquals("128", commonOption(listOf("128")))
        assertEquals("title", commonOption(listOf("title", "title")))
        assertEquals("", commonOption(listOf("en", "fr", "en")))
        assertEquals("", commonOption(listOf("", "en")))
    }

    @Test fun cutsKeepTheirOrderAndTrailingDelimiter() {
        assertEquals("", downloadSections(emptyList()))
        assertEquals("0-10;20-30;", downloadSections(listOf("0-10", "20-30")))
    }

    @Test fun codecPrefersExplicitEncodingThenVideoThenAudio() {
        val format = Format(encoding = "h264", vcodec = "vp9", acodec = "opus")
        assertEquals("H264", format.displayCodec())
        assertEquals("VP9", format.copy(encoding = "").displayCodec())
        assertEquals("OPUS", format.copy(encoding = "", vcodec = "none").displayCodec())
        assertEquals("", Format().displayCodec())
    }

    @Test fun formatSizeIncludesAllSelectedTracksAndPropagatesEstimates() {
        val video = Format(filesize = 100)
        val tracks = listOf(Format(filesize = 12), Format(filesize = 20, isFilesizeApprox = true))
        assertEquals(FormatSize(132, true), video.cardSize(tracks, true))
        assertEquals(FormatSize(100, false), video.cardSize(null, true))
        assertEquals(FormatSize(100, true), video.copy(isFilesizeApprox = true).cardSize(emptyList(), true))
        assertEquals(FormatSize(0, false), video.cardSize(tracks, false))
    }

    @Test fun detailsShowKnownSizesAndMarkEstimates() {
        val format = Format(filesize = 1572864)
        assertEquals("1.5 MB", format.detailsSizeLabel())
        assertEquals("~ 1.5 MB", format.copy(isFilesizeApprox = true).detailsSizeLabel())
    }

    @Test fun detailsHideUnknownSizesInsteadOfShowingAQuestionMark() {
        for (size in listOf(-1L, 0L, 1L)) {
            assertNull(Format(filesize = size, isFilesizeApprox = true).detailsSizeLabel())
        }
    }

    @Test fun unknownAndPlaceholderSizesDoNotBecomeAudioOnlyTotals() {
        val tracks = listOf(Format(filesize = 100))
        for (size in listOf(0L, 1L, 10L)) {
            assertEquals(size, Format(filesize = size).cardSize(tracks, true).bytes)
        }
        assertEquals(111L, Format(filesize = 11).cardSize(tracks, true).bytes)
    }
}
