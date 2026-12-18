package com.deniscerri.ytdl.ui.downloadcard

import android.view.View
import android.widget.TextView
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.database.models.CommandTemplate
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import kotlinx.coroutines.runBlocking

internal fun populateCommandCard(card: MaterialCardView, item: CommandTemplate){
    card.findViewById<TextView>(R.id.title).text = item.title
    card.findViewById<TextView>(R.id.content).text = item.content
    card.alpha = 1f
    card.tag = item.id
}

internal fun configureCommand(
    view: View,
    size: Int,
    shortcutCount: Int,
    newTemplateClicked: () -> Unit,
    editSelectedClicked: () -> Unit,
    shortcutClicked: suspend () -> Unit,
){
    val newTemplate : Chip = view.findViewById(R.id.newTemplate)
    newTemplate.setOnClickListener {
        newTemplateClicked()
    }

    val editSelected : Chip = view.findViewById(R.id.editSelected)
    editSelected.isEnabled = size == 1
    editSelected.setOnClickListener {
        editSelectedClicked()
    }

    val shortcuts = view.findViewById<View>(R.id.shortcut)
    shortcuts.isEnabled = shortcutCount > 0
    shortcuts.setOnClickListener {
        runBlocking {
            shortcutClicked()
        }
    }
}
