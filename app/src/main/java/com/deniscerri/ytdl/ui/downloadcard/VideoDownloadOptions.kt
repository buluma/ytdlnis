package com.deniscerri.ytdl.ui.downloadcard

import android.app.Activity
import android.content.DialogInterface
import android.view.View
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isVisible
import androidx.core.widget.doOnTextChanged
import androidx.preference.PreferenceManager
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.database.models.DownloadItem
import com.deniscerri.ytdl.database.viewmodel.YTDLPViewModel
import com.deniscerri.ytdl.ui.downloadcard.crop.VideoCropListener
import com.deniscerri.ytdl.util.Extensions.createBadge
import com.deniscerri.ytdl.util.UiUtil
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputLayout

internal fun configureVideo(
    view: View,
    context: Activity,
    ytdlpViewModel: YTDLPViewModel,
    items: List<DownloadItem>,
    embedSubsClicked : (Boolean) -> Unit,
    addChaptersClicked: (Boolean) -> Unit,
    splitByChaptersClicked: (Boolean) -> Unit,
    embedThumbnailClicked: (Boolean) -> Unit,
    saveThumbnailClicked: (Boolean) -> Unit,
    sponsorBlockItemsSet: (values: Array<String>, checkedItems: List<Boolean>) -> Unit,
    cutClicked: (VideoCutListener) -> Unit,
    cutValueChanged: (String) -> Unit,
    cutDisabledClicked: () -> Unit,
    mergeCutsChanged: (Boolean) -> Unit,
    cropClicked: (VideoCropListener) -> Unit,
    cropValueChanged: (String) -> Unit,
    cropDisabledClicked: () -> Unit,
    filenameTemplateSet: (String) -> Unit,
    saveSubtitlesClicked: (Boolean) -> Unit,
    saveAutoSubtitlesClicked: (Boolean) -> Unit,
    burnSubtitlesClicked: (Boolean) -> Unit,
    subtitleLanguagesSet: (String) -> Unit,
    removeAudioClicked: (Boolean) -> Unit,
    recodeVideoClicked: (Boolean) -> Unit,
    compatibilityModeClicked: (Boolean) -> Unit,
    alsoDownloadAsAudioClicked: (Boolean) -> Unit,
    extraCommandsClicked: (changed: (newExtraCommandString: String) -> Unit) -> Unit,
    liveFromStart: (Boolean) -> Unit,
    waitForVideo: (Boolean, Int) -> Unit,
    metadataClicked: ((changed: () -> Unit) -> Unit),
){
    val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
    configureMetadataChip(view, context, items, metadataClicked)

    val adjustThumbnail = view.findViewById<Chip>(R.id.thumbnail)
    fun calculateAdjustThumbnailChangeCount() {
        if (items.size == 1) {
            val firstItem = items.first()
            val count = listOf(
                firstItem.SaveThumb,
                firstItem.videoPreferences.embedThumbnail
            )
            adjustThumbnail.createBadge(context, count.filter { it }.size)
        }
    }
    calculateAdjustThumbnailChangeCount()
    adjustThumbnail.setOnClickListener {
        val adjustThumbnailView = context.layoutInflater.inflate(R.layout.video_thumbnail_download_preferences_dialog, null)
        val embedThumb = adjustThumbnailView.findViewById<MaterialSwitch>(R.id.embed_thumbnail)
        val saveThumb = adjustThumbnailView.findViewById<MaterialSwitch>(R.id.save_thumbnail)

        embedThumb!!.isChecked = items.all { it.videoPreferences.embedThumbnail }
        embedThumb.setOnClickListener {
            embedThumbnailClicked(embedThumb.isChecked)
            items.forEach { it.videoPreferences.embedThumbnail = embedThumb.isChecked }
            calculateAdjustThumbnailChangeCount()
        }

        saveThumb!!.isChecked = items.all { it.SaveThumb }
        saveThumb.setOnClickListener {
            saveThumbnailClicked(saveThumb.isChecked)
            items.forEach { it.SaveThumb = saveThumb.isChecked }
            calculateAdjustThumbnailChangeCount()
        }

        val adjustThumbnailDialog = MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.thumbnail))
            .setView(adjustThumbnailView)
            .setIcon(R.drawable.ic_image)
            .setNegativeButton(context.resources.getString(R.string.dismiss)) { _: DialogInterface?, _: Int -> }

        adjustThumbnailDialog.show()
    }


    val adjustChapters = view.findViewById<Chip>(R.id.chapters)
    fun calculateAdjustChaptersChangeCount() {
        if (items.size == 1) {
            val firstItem = items.first()
            val count = listOf(
                firstItem.videoPreferences.addChapters,
                firstItem.videoPreferences.splitByChapters
            )
            adjustChapters.createBadge(context, count.filter { it }.size)
        }
    }

    if(items.size == 1 && items[0].downloadSections.isNotBlank()){
        items.forEach { it.videoPreferences.splitByChapters = false }
    }

    calculateAdjustChaptersChangeCount()
    adjustChapters.setOnClickListener {
        val adjustChapterView = context.layoutInflater.inflate(R.layout.video_chapter_download_preferences_dialog, null)
        val addChapters = adjustChapterView.findViewById<MaterialSwitch>(R.id.add_chapters)
        addChapters!!.isChecked = items.all { it.videoPreferences.addChapters }
        if (items.size == 1 && items[0].downloadSections.isNotBlank()) {
            //chapters would not match the cut video
            addChapters.isEnabled = false
            addChapters.isChecked = false
            items.forEach { it.videoPreferences.addChapters = false }
            addChaptersClicked(false)
            calculateAdjustChaptersChangeCount()
        }
        addChapters.setOnClickListener{
            addChaptersClicked(addChapters.isChecked)
            items.forEach { it.videoPreferences.addChapters = addChapters.isChecked }
            calculateAdjustChaptersChangeCount()
        }

        val splitByChapters = adjustChapterView.findViewById<MaterialSwitch>(R.id.split_by_chapters)
        if(items.size == 1 && items[0].downloadSections.isNotBlank()){
            splitByChapters.isEnabled = false
            splitByChapters.isChecked = false
        }else{
            splitByChapters!!.isChecked = items.all { it.videoPreferences.splitByChapters }
        }
        if (splitByChapters.isChecked){
            items.forEach { it.videoPreferences.addChapters = false }
            addChaptersClicked(false)

            addChapters.isChecked = false
            addChapters.isEnabled = false
        }
        splitByChapters.setOnClickListener {
            if (splitByChapters.isChecked){
                addChapters.isEnabled = false
                addChapters.isChecked = false
                items.forEach { it.videoPreferences.addChapters = false }
                addChaptersClicked(false)
            }else{
                addChapters.isEnabled = true
            }
            splitByChaptersClicked(splitByChapters.isChecked)
            calculateAdjustChaptersChangeCount()
        }

        val adjustChapterDialog = MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.chapters))
            .setView(adjustChapterView)
            .setIcon(R.drawable.ic_chapters)
            .setNegativeButton(context.resources.getString(R.string.dismiss)) { _: DialogInterface?, _: Int -> }

        adjustChapterDialog.show()
    }

    val adjustSubtitles = view.findViewById<Chip>(R.id.adjust_subtitles)
    fun calculateAdjustSubtitlesChangeCount() {
        if (items.size == 1) {
            val firstItem = items.first()
            val count = listOf(
                firstItem.videoPreferences.embedSubs,
                firstItem.videoPreferences.writeSubs,
                firstItem.videoPreferences.writeAutoSubs,
                firstItem.videoPreferences.burnSubs,
            )
            adjustSubtitles.createBadge(context, count.filter { it }.size)
        }
    }
    calculateAdjustSubtitlesChangeCount()
    adjustSubtitles.setOnClickListener {
        val adjustSubtitleView = context.layoutInflater.inflate(R.layout.subtitle_download_preferences_dialog, null)
        val embedSubs = adjustSubtitleView.findViewById<MaterialSwitch>(R.id.embed_subtitles)
        val saveSubtitles = adjustSubtitleView.findViewById<MaterialSwitch>(R.id.save_subs)
        val saveAutoSubtitles = adjustSubtitleView.findViewById<MaterialSwitch>(R.id.save_auto_subs)
        val burnSubtitles = adjustSubtitleView.findViewById<MaterialSwitch>(R.id.burn_subs)
        val subtitleLanguages = adjustSubtitleView.findViewById<ConstraintLayout>(R.id.subtitle_languages)
        val subtitleLanguagesDescription = adjustSubtitleView.findViewById<TextView>(R.id.subtitle)
        subtitleLanguagesDescription.text = items.first().videoPreferences.subsLanguages
        subtitleLanguages.isClickable = embedSubs.isChecked || saveSubtitles.isChecked

        embedSubs!!.isChecked = items.all { it.videoPreferences.embedSubs }
        embedSubs.isEnabled = items.all { !it.videoPreferences.burnSubs }
        embedSubs.setOnClickListener {
            subtitleLanguages.isClickable = embedSubs.isChecked || saveSubtitles.isChecked
            burnSubtitles.isEnabled = !embedSubs.isChecked && (saveSubtitles.isChecked || saveAutoSubtitles.isChecked)
            embedSubsClicked(embedSubs.isChecked)

            items.forEach { it.videoPreferences.embedSubs = embedSubs.isChecked }
            calculateAdjustSubtitlesChangeCount()
        }

        if (items.all { it.videoPreferences.writeSubs}) {
            saveSubtitles.isChecked = true
            subtitleLanguages.visibility = View.VISIBLE
        }

        if (items.all { it.videoPreferences.writeAutoSubs}) {
            saveAutoSubtitles.isChecked = true
            subtitleLanguages.visibility = View.VISIBLE
        }

        if (items.all { it.videoPreferences.burnSubs}) {
            burnSubtitles.isChecked = true
        }

        saveSubtitles.setOnCheckedChangeListener { _, _ ->
            subtitleLanguages.isClickable = embedSubs.isChecked || saveSubtitles.isChecked || saveAutoSubtitles.isChecked
            saveSubtitlesClicked(saveSubtitles.isChecked)
            items.forEach { it.videoPreferences.writeSubs = saveSubtitles.isChecked }

            burnSubtitles.isEnabled = !embedSubs.isChecked && (saveSubtitles.isChecked || saveAutoSubtitles.isChecked)
            if (!burnSubtitles.isEnabled) {
                burnSubtitles.isChecked = false
                burnSubtitlesClicked(burnSubtitles.isChecked)
                items.forEach { it.videoPreferences.burnSubs = burnSubtitles.isChecked }
            }

            calculateAdjustSubtitlesChangeCount()
        }

        saveAutoSubtitles.setOnCheckedChangeListener { _, _ ->
            subtitleLanguages.isClickable = embedSubs.isChecked || saveSubtitles.isChecked || saveAutoSubtitles.isChecked
            saveAutoSubtitlesClicked(saveAutoSubtitles.isChecked)
            items.forEach { it.videoPreferences.writeAutoSubs = saveAutoSubtitles.isChecked }

            burnSubtitles.isEnabled = !embedSubs.isChecked && (saveSubtitles.isChecked || saveAutoSubtitles.isChecked)
            if (!burnSubtitles.isEnabled) {
                burnSubtitles.isChecked = false
                burnSubtitlesClicked(burnSubtitles.isChecked)
                items.forEach { it.videoPreferences.burnSubs = burnSubtitles.isChecked }
            }

            calculateAdjustSubtitlesChangeCount()
        }

        subtitleLanguages.isClickable = embedSubs.isChecked || saveSubtitles.isChecked
        subtitleLanguages.setOnClickListener {
            val currentSubtitleLang = commonOption(items.map { it.videoPreferences.subsLanguages })
                .ifEmpty { sharedPreferences.getString("subs_lang", ".*-orig")!! }

            val availabeSubtitles = if (items.size == 1) items[0].availableSubtitles else listOf()
            UiUtil.showSubtitleLanguagesDialog(context, availabeSubtitles, currentSubtitleLang){
                subtitleLanguagesSet(it)
                subtitleLanguagesDescription.text = it
            }
        }

        burnSubtitles.isEnabled = saveSubtitles.isChecked || saveAutoSubtitles.isChecked
        burnSubtitles.setOnCheckedChangeListener { _, _ ->
            burnSubtitlesClicked(burnSubtitles.isChecked)
            embedSubs.isEnabled = !burnSubtitles.isChecked
            items.forEach { it.videoPreferences.burnSubs = burnSubtitles.isChecked }
            calculateAdjustSubtitlesChangeCount()
        }

        val adjustSubtitleDialog = MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.subtitles))
            .setView(adjustSubtitleView)
            .setIcon(R.drawable.ic_subtitles)
            .setNegativeButton(context.resources.getString(R.string.dismiss)) { _: DialogInterface?, _: Int -> }

        adjustSubtitleDialog.show()
    }

    if (items.size == 1){
        val adjustAudio = view.findViewById<Chip>(R.id.adjust_audio)
        fun calculateAdjustAudioChanges() {
            val count = listOf(items.first().videoPreferences.removeAudio, items.first().videoPreferences.alsoDownloadAsAudio)
            adjustAudio.createBadge(context, count.filter { it }.size)
        }
        calculateAdjustAudioChanges()
        adjustAudio.setOnClickListener {
            val adjustAudioView = context.layoutInflater.inflate(R.layout.audio_download_preferences_dialog, null)
            adjustAudioView.findViewById<MaterialSwitch>(R.id.remove_audio).apply {
                isChecked = items.first().videoPreferences.removeAudio
                setOnCheckedChangeListener { _, b ->
                    removeAudioClicked(b)
                    items.first().videoPreferences.removeAudio = b
                    calculateAdjustAudioChanges()
                }
            }

            adjustAudioView.findViewById<MaterialSwitch>(R.id.also_download_audio).apply {
                isChecked = items.first().videoPreferences.alsoDownloadAsAudio
                setOnCheckedChangeListener { _, b ->
                    alsoDownloadAsAudioClicked(b)
                    items.first().videoPreferences.alsoDownloadAsAudio = b
                    calculateAdjustAudioChanges()
                }
            }

            val adjustAudioDialog = MaterialAlertDialogBuilder(context)
                .setTitle(context.getString(R.string.audio))
                .setView(adjustAudioView)
                .setIcon(R.drawable.ic_music)
                .setNegativeButton(context.resources.getString(R.string.dismiss)) { _: DialogInterface?, _: Int -> }

            adjustAudioDialog.show()
        }
        adjustAudio.isEnabled = items.first().container != "gif"
    }else{
        val adjustAudio = view.findViewById<Chip>(R.id.adjust_audio)
        adjustAudio.isVisible = false
        val removeAudio = view.findViewById<Chip>(R.id.remove_audio)
        removeAudio.isVisible = true
        removeAudio.isChecked = items.all { it.videoPreferences.removeAudio }
        removeAudio.setOnCheckedChangeListener { _, _ ->
            removeAudioClicked(removeAudio.isChecked)
        }
        removeAudio.isEnabled = !items.any { it.container == "gif" }
    }

    val recodeVideo = view.findViewById<Chip>(R.id.recode_video)
    fun calculateRecodeVideoChanges() {
        if (items.size == 1) {
            val count = listOf(items.first().videoPreferences.recodeVideo, items.first().videoPreferences.compatibilityMode)
            recodeVideo.createBadge(context, count.filter { it }.size)
        }
    }
    calculateRecodeVideoChanges()
    recodeVideo.setOnClickListener {
        val adjustVideoView = context.layoutInflater.inflate(R.layout.video_download_preferences_dialog, null)

        val recodeVideoSwitch = adjustVideoView.findViewById<MaterialSwitch>(R.id.recodeVideoSwitch)
        val compatibilityModeSwitch = adjustVideoView.findViewById<MaterialSwitch>(R.id.compatiblityModeSwitch)

        recodeVideoSwitch.apply {
            isChecked = items.all { it.videoPreferences.recodeVideo }
            setOnClickListener { _ ->
                recodeVideoClicked(isChecked)

                compatibilityModeSwitch.isChecked = false
                compatibilityModeClicked(false)
                recodeVideo.createBadge(context, if (isChecked) 1 else 0)
            }
        }

        compatibilityModeSwitch.apply {
            isChecked = items.first().videoPreferences.compatibilityMode
            setOnClickListener { _ ->
                compatibilityModeClicked(isChecked)

                recodeVideoSwitch.isChecked = false
                recodeVideoClicked(false)
                recodeVideo.createBadge(context, if (isChecked) 1 else 0)
            }
        }

        val adjustVideoDialog = MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.recode_video))
            .setView(adjustVideoView)
            .setIcon(R.drawable.baseline_video_metadata)
            .setNegativeButton(context.resources.getString(R.string.ok)) { _: DialogInterface?, _: Int -> }

        adjustVideoDialog.show()
    }
    recodeVideo.isEnabled = items.first().container != "gif" && items.first().videoPreferences.cropValues.isBlank()


    val adjustLiveStream = view.findViewById<Chip>(R.id.adjust_live_stream)
    fun calculateLiveStreamChanges() {
        if (items.size == 1) {
            val count = listOf(items.first().videoPreferences.waitForVideoMinutes > 0, items.first().videoPreferences.liveFromStart)
            adjustLiveStream.createBadge(context, count.filter { it }.size)
        }
    }
    calculateLiveStreamChanges()
    if (items.size == 1) {
        adjustLiveStream.setOnClickListener {
            val adjustLiveStreamView = context.layoutInflater.inflate(R.layout.livestream_download_preferences_dialog, null)
            val liveFromStartSwitch = adjustLiveStreamView.findViewById<MaterialSwitch>(R.id.live_from_start)
            val waitForVideoSwitch = adjustLiveStreamView.findViewById<MaterialSwitch>(R.id.wait_for_video)
            val waitForVideoSettings = adjustLiveStreamView.findViewById<View>(R.id.wait_for_video_settings)

            val waitEveryNr = adjustLiveStreamView.findViewById<TextInputLayout>(R.id.every_nr).editText!!

            val item = items.first()

            item.videoPreferences.waitForVideoMinutes.apply {
                if(this > 0) {
                    waitEveryNr.setText(this.toString())
                }
            }

            waitEveryNr.doOnTextChanged { text, start, before, count ->
                var number = 1
                kotlin.runCatching {
                    number = Integer.parseInt(waitEveryNr.text.toString())
                }

                waitForVideo(true, number)
            }

            liveFromStartSwitch.setOnCheckedChangeListener { compoundButton, b ->
                liveFromStart(b)
                items.forEach { it.videoPreferences.liveFromStart = b }
                calculateLiveStreamChanges()
            }

            waitForVideoSwitch.setOnCheckedChangeListener { compoundButton, b ->
                waitForVideoSettings.isVisible = b

                var number = 1
                kotlin.runCatching {
                    number = Integer.parseInt(waitEveryNr.text.toString())
                }

                waitForVideo(b, number)
                items.forEach { it.videoPreferences.waitForVideoMinutes = if (b) number else 0 }
                calculateLiveStreamChanges()
            }

            liveFromStartSwitch.isChecked = item.videoPreferences.liveFromStart
            waitForVideoSwitch.isChecked = item.videoPreferences.waitForVideoMinutes > 0
            waitForVideoSettings.isVisible = waitForVideoSwitch.isChecked

            val adjustLiveStreamDialog = MaterialAlertDialogBuilder(context)
                .setTitle(context.getString(R.string.live_stream))
                .setView(adjustLiveStreamView)
                .setIcon(R.drawable.baseline_live_tv_24)
                .setNegativeButton(context.resources.getString(R.string.dismiss)) { _: DialogInterface?, _: Int -> }

            adjustLiveStreamDialog.show()
        }
    }else {
        adjustLiveStream.isVisible = false
    }

    configureSponsorBlock(view, context, items, sharedPreferences, sponsorBlockItemsSet) {
        it.videoPreferences.sponsorBlockFilters
    }

    val cut = view.findViewById<Chip>(R.id.cut)
    if (items.size > 1 || items.first().url.isEmpty()) cut.isVisible = false
    else{
        cut.setOnClickListener(null)
        val duration = items[0].duration
        if(duration.isNotEmpty() && duration != "-1" && duration != "0:00"){
            val downloadItem = items[0]
            cut.alpha = 1f
            if (downloadItem.downloadSections.isNotBlank()) cut.createBadge(context, downloadItem.downloadSections.count())
            val cutVideoListener = object : VideoCutListener {

                override fun onMergeCuts(merge: Boolean) {
                    mergeCutsChanged(merge)
                    if (merge) {
                        items.forEach {
                            it.videoPreferences.addChapters = false
                        }
                    }
                }

                override fun onChangeCut(list: List<String>) {
                    cut.createBadge(context, list.size)
                    cutValueChanged(downloadSections(list))
                    if (list.isNotEmpty()) {
                        items.forEach {
                            it.videoPreferences.splitByChapters = false
                            it.videoPreferences.addChapters = false
                        }
                        calculateAdjustChaptersChangeCount()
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

    val crop = view.findViewById<Chip>(R.id.crop)
    if (items.size > 1 || items.first().url.isEmpty()) crop.isVisible = false
    else{
        crop.setOnClickListener(null)
        val duration = items[0].duration
        if(duration.isNotEmpty() && duration != "-1" && duration != "0:00"){
            val downloadItem = items[0]
            crop.alpha = 1f
            if (downloadItem.videoPreferences.cropValues.isNotBlank()) crop.createBadge(context, 1)
            val cropVideoListener = object : VideoCropListener {

                override fun onChangeCrop(x: Int, y: Int, w: Int, h: Int, refW: Int, refH: Int) {
                    crop.createBadge(context, 1)
                    cropValueChanged("$x:$y:$w:$h:$refW:$refH")
                }

                override fun onClearCrop() {
                    crop.createBadge(context, 0)
                    cropValueChanged("")
                }
            }
            crop.setOnClickListener {
                cropClicked(cropVideoListener)
            }
        }else{
            crop.alpha = 0.3f
            crop.setOnClickListener {
                cropDisabledClicked()
            }
        }
    }

    configureFilename(view, context, items, ytdlpViewModel, filenameTemplateSet)

    configureExtraCommands(view, context, items, sharedPreferences, extraCommandsClicked)
}
