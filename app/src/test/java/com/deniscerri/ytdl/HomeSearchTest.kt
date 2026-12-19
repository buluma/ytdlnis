package com.deniscerri.ytdl

import com.deniscerri.ytdl.database.models.SearchSuggestionType.*
import com.deniscerri.ytdl.ui.home.*
import org.junit.Assert.*
import org.junit.Test

class HomeSearchTest {
    private val link = "https://example.org/video"

    @Test fun chipsAreTrimmedAndSubmittedBeforeTypedText() {
        assertEquals(listOf("one", "two", " three "),
            homeQueries(listOf(" one ", " ", "two"), " three "))
        assertTrue(homeQueries(listOf(""), "  ").isEmpty())
    }

    @Test fun clipboardKeepsOnlyUrlLinesInOriginalOrder() {
        val input = "  $link \r\nplain text\r$link/2\n\n$link"
        assertEquals(listOf(link, "$link/2", link), clipboardUrls(input) { it.startsWith("https://") })
    }

    @Test fun clipboardPrecedesMatchingHistoryAndProviderSuggestions() {
        val rows = homeSuggestions("cat", listOf("Cats", "dogs", "wildcat"), listOf("cat video"), listOf(link), emptyList())
        assertEquals(listOf(CLIPBOARD, HISTORY, HISTORY, SUGGESTION), rows.map { it.type })
        assertEquals(listOf(link, "Cats", "wildcat", "cat video"), rows.map { it.text })
    }

    @Test fun clipboardIsHiddenOnlyWhenAllLinksAreAlreadyInChips() {
        val links = listOf(link, "$link/2")
        fun rows(chips: List<String>) = homeSuggestions("", emptyList(), emptyList(), links, chips)
        assertTrue(rows(links).isEmpty())
        assertEquals(links.joinToString("\n"), rows(listOf(link)).single().text)
        assertTrue(homeSuggestions("", emptyList(), emptyList(), emptyList(), emptyList()).isEmpty())
    }

    @Test fun onlySingleUrlsCanBypassSearch() {
        fun route(queries: List<String>, quick: Boolean = true, command: Boolean = false, card: Boolean = true) =
            homeSearchAction(queries, quick, command, card) { it.startsWith("https://") }
        assertEquals(HomeSearchAction.SEARCH, route(emptyList()))
        assertEquals(HomeSearchAction.SEARCH, route(listOf("cats")))
        assertEquals(HomeSearchAction.SEARCH, route(listOf(link, link), command = true))
        assertEquals(HomeSearchAction.SEARCH, route(listOf(link), quick = false))
        assertEquals(HomeSearchAction.SHOW_CARD, route(listOf(link)))
        assertEquals(HomeSearchAction.QUEUE, route(listOf(link), quick = false, command = true, card = false))
    }
}
