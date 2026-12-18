package com.deniscerri.ytdl.work

import android.content.Context
import com.afollestad.materialdialogs.utils.MDUtil.getStringArray
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.util.Extensions.fixYtdlpPath
import com.deniscerri.ytdl.util.FileUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val moveFilesRegex = Regex("""^\[MoveFiles]\s+Moving file ".*" to "(.*)"\s*$""")
private val temporaryFile = Regex("""(^config.*.\.txt$)|(rList)|(.*.part-Frag.*)|(.*.live_chat)|(.*.ytdl)""")

internal fun directDownloadPaths(output: String): List<String> {
    val lines = output.lineSequence()
    val afterMove = lines.filter { it.startsWith("'/storage") }
    val chapters = lines.filter { it.startsWith("[SplitChapters]") && it.contains("Destination: ") }
        .map { it.substringAfter("Destination: ") }
    val moved = lines.mapNotNull { moveFilesRegex.find(it)?.groupValues?.get(1) }
    return (afterMove + chapters + moved)
        .map { it.trim().removeSurrounding("'").removeSurrounding("\"").fixYtdlpPath() }
        .filter { it.isNotBlank() }
        .distinct()
        .toList()
}

internal data class DownloadFiles(val paths: List<String>, val moveFailed: Boolean)

internal fun downloadFiles(paths: List<String>, cache: File, nonMediaExtensions: List<String>): DownloadFiles {
    fun isMedia(path: String) = nonMediaExtensions.none { path.endsWith(it) }
    val media = paths.filter(::isMedia).distinct().sortedBy { File(it).lastModified() }

    // Media left in cache with nothing at the destination indicates a failed move
    // (missing folder or lost permission), not a successful download with no file.
    val moveFailed = media.isEmpty() && cache.walk().any {
        it.isFile && it.length() > 0 && !temporaryFile.matches(it.name) && isMedia(it.name)
    }
    return DownloadFiles(media, moveFailed)
}

internal suspend fun collectDownloadFiles(
    context: Context,
    cache: File,
    destination: String,
    keepCache: Boolean,
    directOutput: String?,
    progress: (Int, String) -> Unit,
    onMoveError: (Exception) -> Unit
): DownloadFiles {
    val direct = directOutput?.let(::directDownloadPaths).orEmpty()
    // Move files manually if using an external provider.
    val moved = try {
        val paths = withContext(Dispatchers.IO) {
            FileUtil.moveFile(cache.absoluteFile, context, destination, keepCache) {
                progress(it, "Moving file to ${FileUtil.formatPath(destination)}")
            }
        }.filterNot { it.matches(Regex("""\.(description)|(txt)$""")) }
        if (paths.isNotEmpty()) progress(100, "Moved file to ${FileUtil.formatPath(destination)}")
        paths
    } catch (e: Exception) {
        onMoveError(e)
        emptyList()
    }
    val nonMedia = context.getStringArray(R.array.thumbnail_containers_values).toList() +
        context.getStringArray(R.array.sub_formats_values).filter { it.isNotBlank() } +
        listOf("description", "txt")
    return downloadFiles(direct + moved, cache, nonMedia)
}
