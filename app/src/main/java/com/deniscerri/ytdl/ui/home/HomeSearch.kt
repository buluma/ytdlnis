package com.deniscerri.ytdl.ui.home

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context.CLIPBOARD_SERVICE
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.util.Patterns
import android.view.MotionEvent
import android.view.View
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.database.models.SearchSuggestionType
import com.deniscerri.ytdl.database.viewmodel.ResultViewModel
import com.deniscerri.ytdl.ui.adapter.SearchSuggestionsAdapter
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.search.SearchBar
import com.google.android.material.search.SearchView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class HomeSearch(
    private val activity: Activity,
    root: View,
    owner: LifecycleOwner,
    private val prefs: SharedPreferences,
    private val results: ResultViewModel,
    private val submit: (List<String>) -> Unit
) : SearchSuggestionsAdapter.OnItemClickListener {
    private val scope = owner.lifecycleScope
    private val search = root.findViewById<SearchView>(R.id.search_view)
    private val bar = root.findViewById<SearchBar>(R.id.search_bar)
    private val providers = root.findViewById<ChipGroup>(R.id.providers)
    private val divider = root.findViewById<View>(R.id.chipGroupDivider)
    private val chips = root.findViewById<ChipGroup>(R.id.queries)
    private val chipPanel = root.findViewById<View>(R.id.queries_constraint)
    private val clipboardButton = root.findViewById<ExtendedFloatingActionButton>(R.id.copied_url_fab)
    private val adapter = SearchSuggestionsAdapter(this, activity)
    private var lookup: Job? = null
    private var showClipboard = false

    init {
        root.findViewById<RecyclerView>(R.id.search_suggestions_recycler).apply {
            layoutManager = LinearLayoutManager(activity)
            adapter = this@HomeSearch.adapter
            itemAnimator = null
            isNestedScrollingEnabled = false
        }
        bindProviders()
        bindInput()
        root.findViewById<View>(R.id.init_search_query).setOnClickListener { submitQueries() }
        chips.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> chipPanel.isVisible = chips.childCount > 0 }
    }

    private fun bindProviders() {
        val names = activity.resources.getStringArray(R.array.search_engines)
        activity.resources.getStringArray(R.array.search_engines_values).forEachIndexed { index, value ->
            val chip = activity.layoutInflater.inflate(R.layout.filter_chip, providers, false) as Chip
            chip.text = names[index]
            chip.id = index
            chip.tag = value
            chip.setOnClickListener { prefs.edit().putString("search_engine", value).apply() }
            providers.addView(chip)
        }
        search.addTransitionListener { _, _, state ->
            if (state == SearchView.TransitionState.SHOWN) {
                val selected = prefs.getString("search_engine", "ytsearch")
                providers.children.forEach { if (it.tag == selected) (it as Chip).isChecked = true }
                showProviders(bar.text.toString())
                refreshSuggestions()
            }
        }
    }

    private fun showProviders(text: String) {
        val visible = !Patterns.WEB_URL.matcher(text).matches()
        providers.isVisible = visible
        divider.isVisible = visible
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindInput() {
        val input = search.editText
        val rtl = activity.resources.getBoolean(R.bool.is_right_to_left)
        input.doAfterTextChanged {
            if (search.currentTransitionState == SearchView.TransitionState.SHOWN) refreshSuggestions()
        }
        input.setOnTouchListener { _, event ->
            if (event.action != MotionEvent.ACTION_UP) return@setOnTouchListener false
            val icon = input.compoundDrawables[if (rtl) 0 else 2] ?: return@setOnTouchListener false
            val hit = if (rtl) event.x < input.left - icon.bounds.width() else event.x > input.right - icon.bounds.width()
            if (hit) {
                addChip(input.text.toString())
                input.setText("")
            }
            hit
        }
        input.setOnEditorActionListener { _, _, _ ->
            submitQueries()
            true
        }
    }

    private fun chipTexts() = chips.children.map { (it as Chip).text.toString() }.toList()

    private fun addChip(text: String) {
        if (chips.children.any { (it as Chip).text.toString() == text }) return
        val chip = activity.layoutInflater.inflate(R.layout.input_chip, chips, false) as Chip
        chip.text = text
        chip.chipBackgroundColor = ColorStateList.valueOf(MaterialColors.getColor(activity, R.attr.colorSecondaryContainer, Color.BLACK))
        chip.setOnClickListener {
            chips.removeView(chip)
            chipPanel.isVisible = chips.childCount > 0
        }
        chips.addView(chip)
        chipPanel.isVisible = true
    }

    private fun submitQueries() {
        val queries = homeQueries(chipTexts(), search.editText.text.toString())
        chips.removeAllViews()
        if (queries.isEmpty()) return
        if (queries.size == 1) bar.setText(search.text)
        search.hide()
        if (!prefs.getBoolean("incognito", false)) {
            queries.forEach { results.addSearchQueryToHistory(it) }
        }
        submit(queries)
    }

    private fun refreshSuggestions() {
        val query = search.editText.text.toString()
        val icon = if (query.isEmpty()) 0 else R.drawable.ic_plus
        search.editText.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, icon, 0)
        showProviders(query)
        lookup?.cancel()
        lookup = scope.launch {
            val rows = withContext(Dispatchers.IO) {
                val history = results.getSearchHistory().map { it.query }
                val suggestions = if (prefs.getBoolean("search_suggestions", false)) {
                    results.getSearchSuggestions(query)
                } else emptyList()
                val (clipboard, selected) = withContext(Dispatchers.Main) { readClipboard().orEmpty() to chipTexts() }
                homeSuggestions(query, history, suggestions, clipboard, selected)
            }
            adapter.submitList(rows)
        }
    }

    fun clearHistory() {
        lookup?.cancel()
        results.deleteAllSearchQueryHistory()
        adapter.submitList(emptyList())
    }

    private fun readClipboard(): List<String>? {
        if (!prefs.getBoolean("check_clipboard_home", true)) return null
        val clipboard = activity.getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val clip = try {
            clipboard.primaryClip
        } catch (_: SecurityException) {
            null
        } ?: return null
        if (clip.itemCount == 0) return null
        val text = clip.getItemAt(0).text ?: return null
        return clipboardUrls(text.toString()) { Patterns.WEB_URL.matcher(it).matches() }
    }

    fun setSelecting(selecting: Boolean) {
        clipboardButton.isVisible = !selecting && showClipboard
    }

    fun refresh() {
        if (search.currentTransitionState == SearchView.TransitionState.SHOWN) refreshSuggestions()
        clipboardButton.post {
            scope.launch {
                val urls = readClipboard()
                if (urls != null) {
                    showClipboard = urls.isNotEmpty()
                    clipboardButton.isVisible = showClipboard
                    clipboardButton.setOnClickListener {
                        if (urls.size == 1) {
                            onSearchSuggestionClick(urls.first())
                        } else {
                            bar.performClick()
                            scope.launch {
                                delay(500)
                                urls.forEach { onSearchSuggestionAdd(it) }
                            }
                        }
                    }
                }
                clipboardButton.extend()
                delay(1000)
                clipboardButton.shrink()
            }
        }
    }

    override fun onSearchSuggestionClick(text: String) {
        if ('\n' in text) {
            text.split("\n").forEach { onSearchSuggestionAdd(it) }
        } else {
            showClipboard = false
            clipboardButton.isVisible = false
            search.setText(text)
            submitQueries()
        }
    }

    override fun onSearchSuggestionAdd(text: String) {
        text.split("\n").forEach(::addChip)
        search.editText.setText("")
        val rows = adapter.getList()
        if (rows.firstOrNull()?.type == SearchSuggestionType.CLIPBOARD) adapter.submitList(rows.drop(1))
    }

    override fun onSearchSuggestionLongClick(text: String, position: Int) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.you_are_going_to_delete) + " \"" + text + "\"!")
            .setNegativeButton(R.string.cancel) { dialog, _ -> dialog.cancel() }
            .setPositiveButton(R.string.ok) { _, _ ->
                results.removeSearchQueryFromHistory(text)
                refreshSuggestions()
            }
            .show()
    }

    override fun onSearchSuggestionAddToSearchBar(text: String) {
        search.editText.setText(text)
        search.editText.setSelection(search.editText.length())
    }
}
