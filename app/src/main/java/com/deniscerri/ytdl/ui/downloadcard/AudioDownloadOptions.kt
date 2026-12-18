package com.deniscerri.ytdl.ui.downloadcard

import android.app.Activity
import android.content.DialogInterface
import android.view.View
import androidx.core.view.isVisible
import androidx.preference.PreferenceManager
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.database.models.DownloadItem
import com.deniscerri.ytdl.database.viewmodel.YTDLPViewModel
import com.deniscerri.ytdl.util.Extensions.createBadge
import com.deniscerri.ytdl.util.UiUtil
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

internal fun configureAudio(
    view: View,
    context: Activity,
    ytdlpViewModel: YTDLPViewModel,
    items: List<DownloadItem>,
    embedThumbClicked: (Boolean) -> Unit,
    cropThumbClicked: (Boolean) -> Unit,
    splitByChaptersClicked: (Boolean) -> Unit,
    bitrateSet: (String) -> Unit,
    filenameTemplateSet: (String) -> Unit,
    sponsorBlockItemsSet: (Array<String>, List<Boolean>) -> Unit,
    cutClicked: (VideoCutListener) -> Unit,
    cutDisabledClicked: () -> Unit,
    cutValueChanged: (String) -> Unit,
    mergeCutsChanged: (Boolean) -> Unit,
    extraCommandsClicked: (changed: (newExtraCommandString: String) -> Unit) -> Unit,
    metadataClicked: ((changed: () -> Unit) -> Unit),
    lyricsClicked: ((changed: () -> Unit) -> Unit)? = null,
    lyricsChanged: (() -> Unit)? = null
){
    val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
    configureMetadataChip(view, context, items, metadataClicked)

    val lyrics = view.findViewById<Chip>(R.id.lyrics)
    fun updateLyricsBadge() {
        if (items.size == 1) {
            val prefs = items.first().audioPreferences
            lyrics.createBadge(context, if (prefs.embedLyrics || prefs.saveLrc) 1 else 0)
        }
    }
    updateLyricsBadge()
    lyrics.setOnClickListener {
        //the preview sheet needs a single item, otherwise just offer the toggles
        if (items.size == 1 && lyricsClicked != null) {
            lyricsClicked { updateLyricsBadge() }
            return@setOnClickListener
        }

        val lyricsView = context.layoutInflater.inflate(R.layout.audio_lyrics_download_preferences_dialog, null)
        val embedLyrics = lyricsView.findViewById<MaterialSwitch>(R.id.embed_lyrics)
        val saveLrc = lyricsView.findViewById<MaterialSwitch>(R.id.save_lrc)
        embedLyrics.isChecked = items.all { it.audioPreferences.embedLyrics }
        saveLrc.isChecked = items.all { it.audioPreferences.saveLrc }
        embedLyrics.setOnClickListener {
            items.forEach { it.audioPreferences.embedLyrics = embedLyrics.isChecked }
            updateLyricsBadge()
            lyricsChanged?.invoke()
        }
        saveLrc.setOnClickListener {
            items.forEach { it.audioPreferences.saveLrc = saveLrc.isChecked }
            updateLyricsBadge()
            lyricsChanged?.invoke()
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.lyrics))
            .setView(lyricsView)
            .setIcon(R.drawable.ic_lyrics)
            .setNegativeButton(context.resources.getString(R.string.dismiss)) { _: DialogInterface?, _: Int -> }
            .show()
    }

    val adjustThumbnail = view.findViewById<Chip>(R.id.thumbnail)
    fun calculateAdjustThumbnailChangeCount() {
        if (items.size == 1) {
            val firstItem = items.first()
            val count = listOf(
                firstItem.audioPreferences.embedThumb,
                firstItem.audioPreferences.cropThumb
            )
            adjustThumbnail.createBadge(context, count.filter { it == true }.size)
        }
    }
    calculateAdjustThumbnailChangeCount()
    adjustThumbnail.setOnClickListener {
        val adjustThumbnailView = context.layoutInflater.inflate(R.layout.audio_thumbnail_download_preferences_dialog, null)
        val embedThumb = adjustThumbnailView.findViewById<MaterialSwitch>(R.id.embed_thumbnail)
        val cropThumb = adjustThumbnailView.findViewById<MaterialSwitch>(R.id.crop_thumbnail)

        embedThumb!!.isChecked = items.all { it.audioPreferences.embedThumb }
        cropThumb.isVisible = embedThumb.isChecked

        embedThumb.setOnClickListener {
            embedThumbClicked(embedThumb.isChecked)
            cropThumb.isVisible = embedThumb.isChecked
            items.forEach { it.audioPreferences.embedThumb = embedThumb.isChecked }
            calculateAdjustThumbnailChangeCount()
        }

        cropThumb!!.isChecked = items.all { it.audioPreferences.cropThumb == true }
        cropThumb.setOnClickListener {
            cropThumbClicked(cropThumb.isChecked)
            items.forEach { it.audioPreferences.cropThumb = cropThumb.isChecked }
            calculateAdjustThumbnailChangeCount()
        }

        val adjustThumbnailDialog = MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.thumbnail))
            .setView(adjustThumbnailView)
            .setIcon(R.drawable.ic_image)
            .setNegativeButton(context.resources.getString(R.string.dismiss)) { _: DialogInterface?, _: Int -> }

        adjustThumbnailDialog.show()
    }

    val splitByChapters = view.findViewById<Chip>(R.id.split_by_chapters)
    if (items.size == 1 && items[0].downloadSections.isNotBlank()){
        splitByChapters.isEnabled = false
        splitByChapters.isChecked = false
    }else{
        splitByChapters!!.isChecked = items.all { it.audioPreferences.splitByChapters }
    }

    splitByChapters.setOnClickListener {
        splitByChaptersClicked(splitByChapters.isChecked)
    }

    val bitrate = view.findViewById<Chip>(R.id.audio_bitrate)
    bitrate.apply {
        fun changeLabelText(newVal: String) {
            if(newVal.isBlank()) return
            val t = context.getString(R.string.bitrate) + " (${newVal})"
            text = t
        }

        fun getCurrentBitrate() = commonOption(items.map { it.audioPreferences.bitrate })

        changeLabelText(getCurrentBitrate())

        setOnClickListener {
            UiUtil.showAudioBitrateDialog(context, getCurrentBitrate()) {
                var newText = context.getString(R.string.bitrate)
                if (it.isNotBlank()) {
                    newText += " (${it})"
                }
                text = newText
                bitrateSet(it)
            }
        }
    }

    configureFilename(view, context, items, ytdlpViewModel, filenameTemplateSet)

    configureSponsorBlock(view, context, items, sharedPreferences, sponsorBlockItemsSet) {
        it.audioPreferences.sponsorBlockFilters
    }

    val cut = view.findViewById<Chip>(R.id.cut)
    if (items.size > 1 || items.first().url.isEmpty()) cut.isVisible = false
    else{
        cut.setOnClickListener(null)
        val downloadItem = items[0]
        val duration = downloadItem.duration
        if (duration.isNotEmpty() && duration != "-1" && duration != "0:00"){
            cut.alpha = 1f
            if (downloadItem.downloadSections.isNotBlank()) {
                cut.createBadge(context, downloadItem.downloadSections.count())
            }
            val cutVideoListener = object : VideoCutListener {

                override fun onMergeCuts(merge: Boolean) {
                    mergeCutsChanged(merge)
                }

                override fun onChangeCut(list: List<String>) {
                    cut.createBadge(context, list.size)
                    cutValueChanged(downloadSections(list))
                    if (list.isEmpty()) {
                        splitByChapters.isEnabled = true
                        splitByChapters.isChecked = downloadItem.audioPreferences.splitByChapters
                    } else {
                        splitByChapters.isEnabled = false
                        splitByChapters.isChecked = false
                    }
                }
            }
            cut.setOnClickListener {
                cutClicked(cutVideoListener)
            }

        }else{
            cut.alpha = 0.3f
            cut.setOnClickListener {
                cutDisabledClicked()
            }
        }
    }

    configureExtraCommands(view, context, items, sharedPreferences, extraCommandsClicked)
}
