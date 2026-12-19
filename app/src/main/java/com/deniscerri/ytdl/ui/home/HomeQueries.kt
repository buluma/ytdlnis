package com.deniscerri.ytdl.ui.home

import com.deniscerri.ytdl.database.models.SearchSuggestionItem
import com.deniscerri.ytdl.database.models.SearchSuggestionType

internal fun homeQueries(chips: List<String>, typed: String): List<String> = buildList {
    chips.forEach { text ->
        val query = text.trim { it <= ' ' }
        if (query.isNotEmpty()) add(query)
    }
    if (typed.isNotBlank()) add(typed)
}

internal fun clipboardUrls(text: String, isUrl: (String) -> Boolean): List<String> =
    text.lines().map { it.trim() }.filter(isUrl)

internal fun homeSuggestions(
    query: String,
    history: List<String>,
    suggestions: List<String>,
    clipboard: List<String>,
    chips: List<String>
): List<SearchSuggestionItem> = buildList {
    if (clipboard.any { url -> chips.none { it.contains(url) } }) {
        add(SearchSuggestionItem(clipboard.joinToString("\n"), SearchSuggestionType.CLIPBOARD))
    }
    history.filter { it.contains(query, ignoreCase = true) }.forEach {
        add(SearchSuggestionItem(it, SearchSuggestionType.HISTORY))
    }
    suggestions.forEach { add(SearchSuggestionItem(it, SearchSuggestionType.SUGGESTION)) }
}

internal enum class HomeSearchAction { SEARCH, SHOW_CARD, QUEUE }

internal fun homeSearchAction(
    queries: List<String>, quick: Boolean, command: Boolean, card: Boolean, isUrl: (String) -> Boolean
): HomeSearchAction = when {
    (!quick && !command) || queries.size != 1 || !isUrl(queries.first()) -> HomeSearchAction.SEARCH
    card -> HomeSearchAction.SHOW_CARD
    else -> HomeSearchAction.QUEUE
}
