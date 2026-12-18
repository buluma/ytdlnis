package com.deniscerri.ytdl.ui.downloadcard

import android.app.Activity
import android.content.DialogInterface
import android.content.SharedPreferences
import android.view.View
import androidx.core.view.isVisible
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.database.enums.MetadataTag
import com.deniscerri.ytdl.database.models.DownloadItem
import com.deniscerri.ytdl.database.viewmodel.YTDLPViewModel
import com.deniscerri.ytdl.util.Extensions.createBadge
import com.deniscerri.ytdl.util.UiUtil
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal fun commonOption(values: List<String>): String =
    values.firstOrNull()?.takeIf { first -> values.all { it == first } }.orEmpty()

internal fun downloadSections(cuts: List<String>) = cuts.joinToString("") { "$it;" }

internal fun checkedSponsorFilters(values: Array<String>, selections: List<List<String>>): MutableList<Boolean> =
    values.mapTo(mutableListOf()) { value -> selections.all { value in it } }

internal fun configureMetadataChip(view: View, context: Activity, items: List<DownloadItem>, clicked: ((changed: () -> Unit) -> Unit)?) {
    val chip = view.findViewById<Chip>(R.id.metadata_chip)
    chip.isVisible = clicked != null
    if (clicked == null) return
    fun updateBadge() = chip.createBadge(context, if (items.size > 1) 0 else MetadataTag.tagsOf(items.first())?.size ?: 0)
    updateBadge()
    chip.setOnClickListener { clicked { updateBadge() } }
}

internal fun configureFilename(
    view: View, context: Activity, items: List<DownloadItem>, ytdlpViewModel: YTDLPViewModel,
    filenameTemplateSet: (String) -> Unit
) {
    view.findViewById<Chip>(R.id.filename_template).setOnClickListener {
        UiUtil.showFilenameTemplateDialog(
            context, commonOption(items.map { it.customFileNameTemplate }),
            ytdlpViewModel = ytdlpViewModel, itemContext = items.singleOrNull(),
            filenameSelected = filenameTemplateSet
        )
    }
}

internal fun configureSponsorBlock(
    view: View, context: Activity, items: List<DownloadItem>, sharedPreferences: SharedPreferences,
    sponsorBlockItemsSet: (Array<String>, List<Boolean>) -> Unit,
    filters: (DownloadItem) -> List<String>
) {
    val sponsorBlock = view.findViewById<Chip>(R.id.sponsorblock_filters)
    sponsorBlock.isEnabled = sharedPreferences.getBoolean("use_sponsorblock", true)
    if (items.size == 1 && sponsorBlock.isEnabled) {
        sponsorBlock.createBadge(context, filters(items.first()).count { it.isNotBlank() })
    }
    sponsorBlock.setOnClickListener {
        val builder = MaterialAlertDialogBuilder(context)
        builder.setTitle(context.getString(R.string.select_sponsorblock_filtering))
        val values = context.resources.getStringArray(R.array.sponsorblock_settings_values)
        val entries = context.resources.getStringArray(R.array.sponsorblock_settings_entries)
        val checkedItems = checkedSponsorFilters(values, items.map(filters))

        builder.setMultiChoiceItems(
            entries,
            checkedItems.toBooleanArray()
        ) { _, which, isChecked ->
            checkedItems[which] = isChecked
        }

        builder.setPositiveButton(
            context.getString(R.string.ok)
        ) { _: DialogInterface?, _: Int ->
            if (items.size == 1) {
                sponsorBlock.createBadge(context, checkedItems.count { it })
            }
            sponsorBlockItemsSet(values, checkedItems)
        }

        // handle the negative button of the alert dialog
        builder.setNegativeButton(
            context.getString(R.string.cancel)
        ) { _: DialogInterface?, _: Int -> }

        val dialog = builder.create()
        dialog.show()
    }
}

internal fun configureExtraCommands(
    view: View, context: Activity, items: List<DownloadItem>, sharedPreferences: SharedPreferences,
    extraCommandsClicked: (changed: (String) -> Unit) -> Unit
) {
    val extraCommands = view.findViewById<Chip>(R.id.extra_commands)
    if (items.size == 1) {
        extraCommands.createBadge(context, if (items.first().extraCommands.isNotBlank()) 1 else 0)
    }
    if (sharedPreferences.getBoolean("use_extra_commands", false)){
        extraCommands.visibility = View.VISIBLE
        extraCommands.setOnClickListener {
            extraCommandsClicked { newExtraCommandString ->
                items.forEach { it.extraCommands = newExtraCommandString }
                if (items.size == 1) {
                    extraCommands.createBadge(context, if (newExtraCommandString.isNotBlank()) 1 else 0)
                }
            }
        }
    }else{
        extraCommands.visibility = View.GONE
    }
}
