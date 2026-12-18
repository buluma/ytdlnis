package com.deniscerri.ytdl

import com.deniscerri.ytdl.database.models.ResultItem
import com.deniscerri.ytdl.database.models.observeSources.SubscriptionFilters
import com.deniscerri.ytdl.database.models.observeSources.missingSubscriptionLinks
import org.junit.Assert.*
import org.junit.Test

class SubscriptionFiltersTest {
    private fun upload(title: String, duration: String = "", url: String = title) =
        ResultItem(0, url, title, "", duration, "", "", "", urls = "", chapters = null)

    @Test fun matchesAnyLiteralPhraseWithExclusionsTakingPriority() {
        val filters = SubscriptionFilters(" Live Set, C++, ,", "trailer, preview")
        val items = listOf("My LIVE set", "C++ tutorial", "C tutorial", "Live set PREVIEW", "Other").map { upload(it) }
        assertEquals(items.take(2), filters.select(items))
    }

    @Test fun durationBoundsAreInclusiveAndUnknownLengthsRequireNoBounds() {
        val items = listOf("0:59", "1:00", "3600", "1:00:00", "1:00:01", "", "LIVE", "0:00", "1:61").mapIndexed { index, duration ->
            upload("video-$index", duration)
        }
        assertEquals(items.slice(1..3), SubscriptionFilters(minMinutes = 1, maxMinutes = 60).select(items))
        assertEquals(items.take(2), SubscriptionFilters(maxMinutes = 1).select(items))
        assertEquals(items, SubscriptionFilters().select(items))
    }

    @Test fun limitCountsDistinctMatchesInSourceOrder() {
        val first = upload("lesson 3")
        val second = upload("lesson 2")
        val source = listOf(upload("trailer"), first, first, second, upload("lesson 1"))
        val filters = SubscriptionFilters(include = "lesson", limit = 2)
        assertEquals(listOf(first, second), filters.select(source))
    }

    @Test fun filteringDoesNotMakeExistingFilesDisappearFromSync() {
        val source = listOf(upload("trailer"), upload("lesson"))
        val filters = SubscriptionFilters(exclude = "trailer")
        assertEquals(listOf(source.last()), filters.select(source))
        assertEquals(setOf("removed"), missingSubscriptionLinks(listOf("trailer", "removed"), source))
    }

    @Test fun emptyOrInvalidFeedCannotTriggerDeletion() {
        val processed = listOf("saved")
        assertTrue(missingSubscriptionLinks(processed, emptyList()).isEmpty())
        assertTrue(missingSubscriptionLinks(processed, listOf(upload("bad", url = ""))).isEmpty())
        assertTrue(SubscriptionFilters().select(listOf(upload("bad", url = ""))).isEmpty())
    }
}
