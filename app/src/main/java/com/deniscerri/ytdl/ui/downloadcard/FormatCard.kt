package com.deniscerri.ytdl.ui.downloadcard

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.util.DisplayMetrics
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isVisible
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.database.models.Format
import com.deniscerri.ytdl.util.FileUtil
import com.deniscerri.ytdl.util.UiUtil
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.card.MaterialCardView
import com.google.android.material.snackbar.Snackbar

internal data class FormatSize(val bytes: Long, val approximate: Boolean)

internal fun Format.cardSize(audio: List<Format>?, showSize: Boolean): FormatSize {
    if (!showSize) return FormatSize(0, false)
    val total = if (filesize > 10L) filesize + audio.orEmpty().sumOf { it.filesize } else filesize
    return FormatSize(total, isFilesizeApprox || audio.orEmpty().any { it.isFilesizeApprox })
}

internal fun Format.detailsSizeLabel(): String? {
    val readable = FileUtil.convertFileSize(filesize)
    if (readable == "?") return null
    return if (isFilesizeApprox) "~ $readable" else readable
}

internal fun Format.displayCodec() = when {
    encoding.isNotEmpty() -> encoding
    vcodec.isNotEmpty() && vcodec != "none" -> vcodec
    else -> acodec
}.uppercase()

@SuppressLint("SetTextI18n")
//return filesize
internal fun populateFormatCard(context: Context, formatCard : MaterialCardView, chosenFormat: Format, audioFormats: List<Format>? = null, showSize: Boolean = true) : Long {
    var formatNote = chosenFormat.format_note
    if (formatNote.isEmpty()) formatNote = context.getString(R.string.defaultValue)
    else if (formatNote == "best") formatNote = context.getString(R.string.best_quality)
    else if (formatNote == "worst") formatNote = context.getString(R.string.worst_quality)

    var container = chosenFormat.container
    if (container == "Default" || container.isBlank()) container = context.getString(R.string.defaultValue)

    formatCard.findViewById<TextView>(R.id.container).text = container.uppercase()
    formatCard.findViewById<TextView>(R.id.format_note).text = formatNote.uppercase()

    formatCard.findViewById<TextView>(R.id.audio_formats).apply {
        if (!audioFormats.isNullOrEmpty()){
            text = "id: " + audioFormats.joinToString("+") { it.format_id }
            visibility = View.VISIBLE
        }else if (chosenFormat.vcodec != "none" && chosenFormat.vcodec != "" && chosenFormat.acodec != "none" && chosenFormat.acodec != "") {
            text = chosenFormat.acodec
            visibility = View.VISIBLE
        }else{
            visibility = View.GONE
        }
        setOnClickListener {
            formatCard.callOnClick()
        }
    }

    formatCard.findViewById<TextView>(R.id.format_id).apply {
        text = "id: ${chosenFormat.format_id}"
        setOnClickListener {
            formatCard.callOnClick()
        }
    }
    val codec = chosenFormat.displayCodec()
    formatCard.findViewById<TextView>(R.id.codec).apply {
        if (codec == "" || codec == "none"){
            visibility = View.GONE
        }else{
            visibility = View.VISIBLE
            text = codec
        }
        setOnClickListener {
            formatCard.callOnClick()
        }
    }


    val (filesize, isApprox) = chosenFormat.cardSize(audioFormats, showSize)
    formatCard.findViewById<TextView>(R.id.file_size).apply {
        @Suppress("UNCHECKED_CAST")
        val defaults = (getTag(R.id.file_size) as? Pair<android.content.res.ColorStateList?, android.content.res.ColorStateList>)
            ?: (androidx.core.view.ViewCompat.getBackgroundTintList(this) to textColors).also { setTag(R.id.file_size, it) }
        var approxShown = false
        if (showSize) {
            val readable = FileUtil.convertFileSize(filesize)
            approxShown = isApprox && readable != "?"
            text = if (approxShown) "~ $readable" else readable
        }else{
            text = "?"
        }
        if (approxShown) {
            androidx.core.view.ViewCompat.setBackgroundTintList(
                this,
                android.content.res.ColorStateList.valueOf(
                    com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorTertiary)
                )
            )
            setTextColor(com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnTertiary))
        } else {
            androidx.core.view.ViewCompat.setBackgroundTintList(this, defaults.first)
            setTextColor(defaults.second)
        }
        setOnClickListener {
            formatCard.callOnClick()
        }
    }

    formatCard.findViewById<TextView>(R.id.bitrate).apply {
        if (chosenFormat.tbr.isNullOrBlank() || (chosenFormat.vcodec.isNotBlank() && chosenFormat.vcodec != "none")) {
            isVisible = false
        }else{
            isVisible = true
            text = chosenFormat.tbr
        }
    }

    return filesize
}

internal fun showFormatDetails(format: Format, activity: Activity){
    val bottomSheet = BottomSheetDialog(activity)
    bottomSheet.requestWindowFeature(Window.FEATURE_NO_TITLE)
    bottomSheet.setContentView(R.layout.format_details_sheet)

    val formatIdParent = bottomSheet.findViewById<ConstraintLayout>(R.id.format_id_parent)
    val formatURLParent = bottomSheet.findViewById<ConstraintLayout>(R.id.format_url_parent)
    val containerParent = bottomSheet.findViewById<ConstraintLayout>(R.id.container_parent)
    val codecParent = bottomSheet.findViewById<ConstraintLayout>(R.id.codec_parent)
    val filesizeParent = bottomSheet.findViewById<ConstraintLayout>(R.id.filesize_parent)
    val formatnoteParent = bottomSheet.findViewById<ConstraintLayout>(R.id.format_note_parent)
    val fpsParent = bottomSheet.findViewById<ConstraintLayout>(R.id.fps_parent)
    val asrParent = bottomSheet.findViewById<ConstraintLayout>(R.id.asr_parent)
    val bitrateParent = bottomSheet.findViewById<ConstraintLayout>(R.id.bitrate_parent)
    val widthParent = bottomSheet.findViewById<ConstraintLayout>(R.id.width_parent)
    val heightParent = bottomSheet.findViewById<ConstraintLayout>(R.id.height_parent)


    val clicker = View.OnClickListener {
        UiUtil.copyToClipboard(((it as ConstraintLayout).getChildAt(1) as TextView).text.toString(), activity)
    }

    val longClicker = View.OnLongClickListener {
        val txt = ((it as ConstraintLayout).getChildAt(1) as TextView).text.toString()
        val snackbar = Snackbar.make(bottomSheet.findViewById(android.R.id.content)!!, txt, Snackbar.LENGTH_LONG)
        snackbar.setAction(android.R.string.copy){
            UiUtil.copyToClipboard(txt, activity)
        }
        val snackbarView: View = snackbar.view
        val snackTextView = snackbarView.findViewById<View>(com.google.android.material.R.id.snackbar_text) as TextView
        snackTextView.maxLines = 9999999
        snackbar.show()
        true
    }

    fun String?.doesntExist() : Boolean { return this.isNullOrBlank() || this == "None"}

    if (format.format_id.doesntExist()) formatIdParent?.visibility = View.GONE
    else {
        formatIdParent?.findViewById<TextView>(R.id.format_id_value)?.text = format.format_id
        formatIdParent?.setOnClickListener(clicker)
        formatIdParent?.setOnLongClickListener(longClicker)
    }

    if (format.url.doesntExist()) formatURLParent?.visibility = View.GONE
    else {
        formatURLParent?.findViewById<TextView>(R.id.format_url_value)?.text = format.url
        formatURLParent?.setOnClickListener(clicker)
        formatURLParent?.setOnLongClickListener(longClicker)
    }


    if (format.container.doesntExist()) containerParent?.visibility = View.GONE
    else {
        containerParent?.findViewById<TextView>(R.id.container_value)?.text = format.container
        containerParent?.setOnClickListener(clicker)
        containerParent?.setOnLongClickListener(longClicker)
    }

    val codecField = format.displayCodec()
    if (codecField.doesntExist()) codecParent?.visibility = View.GONE
    else {
        codecParent?.findViewById<TextView>(R.id.codec_value)?.text = codecField
        codecParent?.setOnClickListener(clicker)
        codecParent?.setOnLongClickListener(longClicker)
    }

    val sizeLabel = format.detailsSizeLabel()
    if (sizeLabel == null) filesizeParent?.visibility = View.GONE
    else {
        filesizeParent?.findViewById<TextView>(R.id.filesize_value)?.text = sizeLabel
        filesizeParent?.setOnClickListener(clicker)
        filesizeParent?.setOnLongClickListener(longClicker)
    }

    if (format.format_note.doesntExist()) formatnoteParent?.visibility = View.GONE
    else {
        formatnoteParent?.findViewById<TextView>(R.id.format_note_value)?.text = format.format_note
        formatnoteParent?.setOnClickListener(clicker)
        formatnoteParent?.setOnLongClickListener(longClicker)
    }

    if (format.fps.doesntExist() || format.fps == "0") fpsParent?.visibility = View.GONE
    else {
        fpsParent?.findViewById<TextView>(R.id.fps_value)?.text = format.fps
        fpsParent?.setOnClickListener(clicker)
        fpsParent?.setOnLongClickListener(longClicker)
    }

    if (format.asr.doesntExist()) asrParent?.visibility = View.GONE
    else {
        asrParent?.findViewById<TextView>(R.id.asr_value)?.text = format.asr
        asrParent?.setOnClickListener(clicker)
        asrParent?.setOnLongClickListener(longClicker)
    }

    if (format.tbr.doesntExist()) bitrateParent?.visibility = View.GONE
    else{
        bitrateParent?.findViewById<TextView>(R.id.bitrate_value)?.text = format.tbr
        bitrateParent?.setOnClickListener(clicker)
        bitrateParent?.setOnLongClickListener(longClicker)
    }

    if (format.width == null || format.width == 0) widthParent?.visibility = View.GONE
    else {
        widthParent?.findViewById<TextView>(R.id.width_value)?.text = format.width.toString()
        widthParent?.setOnClickListener(clicker)
        widthParent?.setOnLongClickListener(longClicker)
    }

    if (format.height == null || format.height == 0) heightParent?.visibility = View.GONE
    else {
        heightParent?.findViewById<TextView>(R.id.height_value)?.text = format.height.toString()
        heightParent?.setOnClickListener(clicker)
        heightParent?.setOnLongClickListener(longClicker)
    }

    bottomSheet.show()
    val displayMetrics = DisplayMetrics()
    activity.windowManager.defaultDisplay.getMetrics(displayMetrics)
    bottomSheet.behavior.peekHeight = displayMetrics.heightPixels
    bottomSheet.window!!.setLayout(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    )
}
