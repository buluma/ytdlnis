package com.deniscerri.ytdl.ui.home

import android.view.View
import androidx.annotation.OptIn
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.database.viewmodel.ResultViewModel
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.badge.BadgeDrawable
import com.google.android.material.badge.BadgeUtils
import com.google.android.material.badge.ExperimentalBadgeUtils
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

@OptIn(ExperimentalBadgeUtils::class)
internal fun bindHomeToolbar(
    toolbar: MaterialToolbar,
    owner: LifecycleOwner,
    resultViewModel: ResultViewModel,
    showAvailableUpdates: () -> Unit,
    showFailedFetches: () -> Unit
) {
    val context = toolbar.context
    toolbar.inflateMenu(R.menu.home_toolbar_menu)
    val failedItem = toolbar.menu.findItem(R.id.failed_fetches)
    val updatesItem = toolbar.menu.findItem(R.id.app_updates)
    // the button is a custom action view, so it doesn't reach the menu item listener
    updatesItem.actionView?.findViewById<View>(R.id.update_button)?.setOnClickListener { showAvailableUpdates() }
    toolbar.setOnMenuItemClickListener { m ->
        when (m.itemId) {
            R.id.failed_fetches -> {
                showFailedFetches()
                true
            }
            R.id.app_updates -> {
                showAvailableUpdates()
                true
            }
            else -> false
        }
    }

    val badge = BadgeDrawable.create(context)
    var badgeAttached = false

    owner.lifecycleScope.launch {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                resultViewModel.availableUpdates.collect { updatesItem.isVisible = it.isNotEmpty() }
            }
            launch {
                resultViewModel.failedQueries.collect { list ->
                    failedItem.isVisible = list.isNotEmpty()
                    badge.number = list.size
                    badge.badgeTextColor = context.getColor(R.color.black)
                    badge.backgroundColor = context.getColor(R.color.white)

                    if (list.isNotEmpty() && !badgeAttached) {
                        // the action view only exists after the toolbar lays out the now visible item
                        toolbar.post {
                            if (failedItem.isVisible && !badgeAttached) {
                                BadgeUtils.attachBadgeDrawable(badge, toolbar, R.id.failed_fetches)
                                badgeAttached = true
                            }
                        }
                    } else if (list.isEmpty() && badgeAttached) {
                        BadgeUtils.detachBadgeDrawable(badge, toolbar, R.id.failed_fetches)
                        badgeAttached = false
                    }
                }
            }
            launch {
                resultViewModel.failedQueriesEvent.collect { count ->
                    Snackbar.make(toolbar, context.resources.getQuantityString(R.plurals.items_failed_to_fetch, count, count), Snackbar.LENGTH_LONG)
                        .setAction(R.string.view) { showFailedFetches() }
                        .show()
                }
            }
        }
    }
}
