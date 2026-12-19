package com.deniscerri.ytdl.database.viewmodel

import android.app.Application
import android.content.SharedPreferences
import android.content.res.Resources
import com.deniscerri.ytdl.database.dao.CommandTemplateDao
import com.deniscerri.ytdl.database.enums.DownloadType
import com.deniscerri.ytdl.database.models.AudioPreferences
import com.deniscerri.ytdl.database.models.CommandTemplate
import com.deniscerri.ytdl.database.models.DownloadItem
import com.deniscerri.ytdl.database.models.Format
import com.deniscerri.ytdl.database.models.HistoryItem
import com.deniscerri.ytdl.database.models.ResultItem
import com.deniscerri.ytdl.database.models.VideoPreferences
import com.deniscerri.ytdl.database.repository.DownloadRepository
import com.deniscerri.ytdl.util.DownloadRules
import com.deniscerri.ytdl.util.FileUtil
import com.deniscerri.ytdl.util.FormatUtil
import com.google.gson.Gson

internal class DownloadItemFactory(
    private val application: Application,
    private val sharedPreferences: SharedPreferences,
    private val commandTemplateDao: CommandTemplateDao,
    private val resources: Resources,
    private val searchPlaylist: String
) {
    private val formatUtil = FormatUtil(application)
    private val downloadRules = DownloadRules(application)
    private var extraCommandsForAudio: List<CommandTemplate> = emptyList()
    private var extraCommandsForVideo: List<CommandTemplate> = emptyList()

    fun loadExtraCommands() {
        if (sharedPreferences.getBoolean("use_extra_commands", false)) {
            extraCommandsForAudio = commandTemplateDao.getAllTemplatesAsExtraCommandsForAudio()
            extraCommandsForVideo = commandTemplateDao.getAllTemplatesAsExtraCommandsForVideo()
        }
    }

    fun getDownloadType(t: DownloadType? = null, url: String) : DownloadType {
        var type = t

        if (type == null){
            val preferredDownloadType = sharedPreferences.getString("preferred_download_type", DownloadType.auto.toString())
            type = if (sharedPreferences.getBoolean("remember_download_type", false)){
                DownloadType.valueOf(sharedPreferences.getString("last_used_download_type",
                    preferredDownloadType)!!)
            }else{
                DownloadType.valueOf(preferredDownloadType!!)
            }
        }

        return resolveDownloadType(type, url)
    }

    fun applySubdirectoryPreferences(currentTemplate: String): String =
        subdirectoryTemplate(currentTemplate, sharedPreferences.getStringSet("save_subdirectory", setOf())!!)

    private fun filenameTemplate(type: DownloadType): String {
        val template = when (type) {
            DownloadType.audio -> sharedPreferences.getString("file_name_template_audio", "%(uploader).30B - %(title).170B")!!
            DownloadType.video -> sharedPreferences.getString("file_name_template", "%(uploader).30B - %(title).170B")!!
            else -> ""
        }
        return applySubdirectoryPreferences(template)
    }

    private fun extraCommands(type: DownloadType, url: String): String {
        val templates = when (type) {
            DownloadType.audio -> extraCommandsForAudio
            DownloadType.video -> extraCommandsForVideo
            else -> emptyList()
        }
        return matchingCommands(templates, url)
    }

    private fun audioPreferences(filters: Set<String>) = AudioPreferences(
        embedThumb = sharedPreferences.getBoolean("embed_thumbnail", false),
        cropThumb = sharedPreferences.getBoolean("crop_thumbnail", false),
        sponsorBlockFilters = ArrayList(filters),
        bitrate = sharedPreferences.getString("audio_bitrate", "")!!,
        embedLyrics = sharedPreferences.getBoolean("embed_lyrics", false),
        saveLrc = sharedPreferences.getBoolean("save_lrc", false)
    )

    private fun videoPreferences(filters: Set<String>) = VideoPreferences(
        embedSubs = sharedPreferences.getBoolean("embed_subtitles", false),
        addChapters = sharedPreferences.getBoolean("add_chapters", false),
        sponsorBlockFilters = ArrayList(filters),
        writeSubs = sharedPreferences.getBoolean("write_subtitles", false),
        writeAutoSubs = sharedPreferences.getBoolean("write_auto_subtitles", false),
        burnSubs = sharedPreferences.getBoolean("burn_subtitles", false),
        subsLanguages = sharedPreferences.getString("subs_lang", ".*-orig")!!,
        recodeVideo = sharedPreferences.getBoolean("recode_video", false),
        compatibilityMode = sharedPreferences.getBoolean("compatible_video", false),
        removeAudio = sharedPreferences.getBoolean("remove_audio", false),
        alsoDownloadAsAudio = sharedPreferences.getBoolean("also_download_audio", false)
    )

    fun createDownloadItemFromResult(result: ResultItem?, url: String = "", givenType: DownloadType) : DownloadItem {
        val resultItem = result ?: emptyResult(url)

        var type = getDownloadType(givenType, resultItem.url)
        if(type == DownloadType.command && commandTemplateDao.getTotalNumber() == 0) type = DownloadType.video

        val customFileNameTemplate = filenameTemplate(type)
        val downloadPath = when(type){
            DownloadType.audio -> sharedPreferences.getString("music_path", FileUtil.getDefaultAudioPath())
            DownloadType.video -> sharedPreferences.getString("video_path",  FileUtil.getDefaultVideoPath())
            else -> sharedPreferences.getString("command_path", FileUtil.getDefaultCommandPath())
        }

        val container = when(type){
            DownloadType.audio -> sharedPreferences.getString("audio_format", "")
            else -> sharedPreferences.getString("video_format", "")
        }


        val filters = sharedPreferences.getStringSet("sponsorblock_filters", emptySet())!!
        val audioPreferences = audioPreferences(filters)
        val videoPreferences = videoPreferences(filters).apply {
            audioFormatIDs = getPreferredAudioFormats(resultItem.formats)
            embedThumbnail = sharedPreferences.getBoolean("video_embed_thumbnail", false)
        }
        val extraCommands = extraCommands(type, resultItem.url)

        val playlist = resultItem.playlistTitle.takeUnless { it == searchPlaylist }.orEmpty()
        val rule = downloadRules.match(type, resultItem.url, playlist)
        rule?.applySubtitles(videoPreferences)
        val preset = rule?.takeIf { it.quality.isNotEmpty() }?.let { matched ->
            val presets = if (type == DownloadType.video) formatUtil.getGenericVideoFormats(resources)
                else formatUtil.getGenericAudioFormats(resources)
            matched.selectPreset(presets)
        }

        return DownloadItem(0,
            resultItem.url,
            resultItem.title,
            resultItem.author,
            resultItem.thumb,
            resultItem.duration,
            type,
            preset ?: getFormat(resultItem.formats, type, resultItem.url),
            rule?.container?.takeIf { it.isNotEmpty() && (type != DownloadType.video || !videoPreferences.compatibilityMode) } ?: container!!,
            "",
            resultItem.formats.toMutableList(),
            rule?.folder?.ifEmpty { null } ?: downloadPath!!, resultItem.website,
            "",
            playlist,
            audioPreferences,
            videoPreferences,
            extraCommands,
            customFileNameTemplate,
            sharedPreferences.getBoolean("write_thumbnail", false),
            DownloadRepository.Status.Queued.toString(),
            0,
            null,
            playlistURL = resultItem.playlistURL,
            playlistIndex = resultItem.playlistIndex,
            incognito = sharedPreferences.getBoolean("incognito", false),
            availableSubtitles = resultItem.availableSubtitles
        )
    }

    fun switchDownloadType(list: List<DownloadItem>, type: DownloadType) : List<DownloadItem>{

        list.forEach {
            val format = getFormat(it.allFormats, type, it.url)
            it.format = format

            var updatedDownloadPath = ""
            var container = ""

            when(type){
                DownloadType.audio -> {
                    updatedDownloadPath = sharedPreferences.getString("music_path", FileUtil.getDefaultAudioPath())!!
                    container = sharedPreferences.getString("audio_format", "")!!
                }
                DownloadType.video -> {
                    updatedDownloadPath = sharedPreferences.getString("video_path", FileUtil.getDefaultVideoPath())!!
                    container = sharedPreferences.getString("video_format", "")!!
                }
                DownloadType.command -> {
                    updatedDownloadPath = sharedPreferences.getString("command_path", FileUtil.getDefaultCommandPath())!!
                    container = ""
                }
                else -> {
                    updatedDownloadPath = ""
                }
            }

            it.downloadPath = updatedDownloadPath
            it.type = type
            it.container = container
        }
        return list
    }

    fun createDownloadItemFromHistory(historyItem: HistoryItem) : DownloadItem {
        val customFileNameTemplate = filenameTemplate(historyItem.type)
        val container = when(historyItem.type){
            DownloadType.audio -> sharedPreferences.getString("audio_format", "Default")!!
            DownloadType.video -> sharedPreferences.getString("video_format", "Default")!!
            else -> ""
        }

        val defaultPath = when(historyItem.type) {
            DownloadType.audio -> FileUtil.getDefaultAudioPath()
            DownloadType.video -> FileUtil.getDefaultVideoPath()
            DownloadType.command -> FileUtil.getDefaultCommandPath()
            else -> ""
        }

        val filters = sharedPreferences.getStringSet("sponsorblock_filters", emptySet())!!
        val extraCommands = extraCommands(historyItem.type, historyItem.url)
        val audioPreferences = audioPreferences(filters)
        val videoPreferences = videoPreferences(filters)
        val path = historyFolder(historyItem.downloadPath, defaultPath)
        return DownloadItem(0,
            historyItem.url,
            historyItem.title,
            historyItem.author,
            historyItem.thumb,
            historyItem.duration,
            historyItem.type,
            historyItem.format,
            container,
            "",
            ArrayList(),
            path,
            historyItem.website,
            "",
            "",
            audioPreferences,
            videoPreferences,
            extraCommands,
            customFileNameTemplate,
            sharedPreferences.getBoolean("write_thumbnail", false),
            DownloadRepository.Status.Queued.toString(),
            0,
            null,
            incognito = sharedPreferences.getBoolean("incognito", false)
        )

    }


    //pass for video download for audio format sorter, so that it wont apply certain preferences that should be only for audio downloads
    fun getFormat(formats: List<Format>, type: DownloadType, url: String? = null, forVideoDownload: Boolean = false, downloadItemContext: DownloadItem? = null) : Format {
        when(type) {
            DownloadType.audio -> {
                return cloneFormat (
                    try {
                        val theFormats = formats.filter { it.vcodec.isBlank() || it.vcodec == "none" }.ifEmpty {
                            formatUtil.getGenericAudioFormats(resources).sortedByDescending { it.filesize }
                        }
                        FormatUtil(application).sortAudioFormats(theFormats, forVideoDownload).first()
                    }catch (e: Exception){
                        formatUtil.getGenericAudioFormats(resources).first()
                    }
                )

            }
            DownloadType.video -> {
                return cloneFormat(
                    try {
                        val theFormats = formats.filter { it.vcodec.isNotBlank() && it.vcodec != "none" }.ifEmpty {
                            formatUtil.getGenericVideoFormats(resources).sortedByDescending { it.filesize }
                        }

                        FormatUtil(application).sortVideoFormats(theFormats, downloadItemContext).first()
                    }catch (e: Exception){
                        formatUtil.getGenericVideoFormats(resources).first()
                    }
                )
            }
            else -> {
                val preferredCommandTemplates = commandTemplateDao.getPreferredCommandTemplates()
                var template : CommandTemplate? = null
                if (url != null) {
                    template = preferredCommandTemplates.firstOrNull { it.urlRegex.isEmpty() || it.urlRegex.any { u ->
                        Regex(u).containsMatchIn(url)
                    } }
                }

                if (template == null) {
                    template = commandTemplateDao.getFirst()
                }
                return generateCommandFormat(
                    template ?: CommandTemplate(
                        0,
                        "",
                        sharedPreferences.getString("lastCommandTemplateUsed", "") ?: "",
                        useAsExtraCommand = false,
                        useAsExtraCommandAudio = false,
                        useAsExtraCommandVideo = false,
                        useAsExtraCommandDataFetching = false
                    )
                )
            }
        }
    }

    private fun cloneFormat(item: Format) : Format {
        val string = Gson().toJson(item, Format::class.java)
        return Gson().fromJson(string, Format::class.java)
    }

    fun getPreferredAudioFormats(formats: List<Format>) : ArrayList<String>{
        val preferredAudioFormats = preferredAudioIds(formats, sharedPreferences.getString("format_id_audio", "").toString())
        if (preferredAudioFormats.isEmpty()){
            val audioF = getFormat(formats, DownloadType.audio, forVideoDownload = true)
            if (!formatUtil.getGenericAudioFormats(resources).contains(audioF)){
                preferredAudioFormats.add(audioF.format_id)
            }
        }
        return preferredAudioFormats
    }

    fun generateCommandFormat(c: CommandTemplate) : Format {
        return Format(
            c.title,
            c.id.toString(),
            "",
            "",
            "",
            0,
            c.content.replace("\n", " ")
        )
    }
}
