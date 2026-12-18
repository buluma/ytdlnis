package com.deniscerri.ytdl.util

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class StorageScan(
    private val folders: List<File>,
    private val history: Set<File>,
    cache: File,
    private val protectedIds: Set<Long>,
    private val playback: Set<File> = emptySet(),
    private val isMedia: (File) -> Boolean
) {
    enum class Kind { DOWNLOAD, DUPLICATE, UNTRACKED, INCOMPLETE, RECOVERABLE, PROTECTED, CACHE }
    data class Entry(val file: File, val bytes: Long, val modified: Long, val kind: Kind, val keep: File? = null)
    data class Report(val files: List<Entry>, val skipped: Int)

    private val downloads = File(cache, "dl")
    private val metadata = File(cache, "infojsons")
    private val extractor = File(cache, "yt-dlp")
    private val partial = Regex("""\.(part(-Frag\d+)?|ytdl|aria2)$""", RegexOption.IGNORE_CASE)
    private fun File.under(root: File) = path.startsWith(root.path + File.separator)

    private fun classify(file: File): Kind? {
        if (file in history && (file.under(metadata) || file.under(extractor))) return Kind.DOWNLOAD
        if (file.under(metadata)) return if (file.name.endsWith(".info.json")) Kind.CACHE else null
        if (file.under(extractor)) return if (file.extension == "json") Kind.CACHE else null
        if (file.under(downloads)) {
            val id = file.relativeTo(downloads).path.substringBefore('/').toLongOrNull() ?: return null
            return when {
                id in protectedIds || file in history -> Kind.PROTECTED
                partial.containsMatchIn(file.name) -> Kind.INCOMPLETE
                isMedia(file) -> Kind.RECOVERABLE
                else -> null
            }
        }
        if (file in history) return Kind.DOWNLOAD
        if (folders.none { file.under(it) }) return null
        return when {
            partial.containsMatchIn(file.name) -> Kind.INCOMPLETE
            isMedia(file) -> Kind.UNTRACKED
            else -> null
        }
    }

    suspend fun scan(): Report {
        val entries = linkedMapOf<File, Entry>()
        val visited = mutableSetOf<File>()
        var skipped = 0
        val context = currentCoroutineContext()
        fun inspect(file: File, historyOnly: Boolean = false) {
            context.ensureActive()
            if (!visited.add(file)) return
            try {
                if (file.canonicalFile != file) return // Never follow symlinks outside the scan roots.
                if (file.isDirectory) {
                    if (historyOnly) return
                    val children = file.listFiles()
                    if (children == null) skipped++ else children.forEach { inspect(it) }
                } else if (file.isFile) {
                    val kind = classify(file) ?: return
                    entries[file] = Entry(file, file.length(), file.lastModified(), kind)
                }
            } catch (_: IOException) {
                skipped++
            } catch (_: SecurityException) {
                skipped++
            }
        }

        (folders + listOf(downloads, metadata, extractor)).distinct().forEach { inspect(it) }
        history.forEach { inspect(it, historyOnly = true) }

        // Hash only size collisions. The retained copy is never offered for bulk cleanup.
        val candidates = entries.values.filter {
            it.bytes > 0 && (it.kind == Kind.UNTRACKED || it.kind == Kind.DOWNLOAD) && isMedia(it.file)
        }
        for (group in candidates.groupBy { it.bytes }.values) {
            if (group.size < 2) continue
            val originals = mutableMapOf<List<Byte>, File>()
            for (entry in group.sortedWith(compareBy({ it.kind != Kind.DOWNLOAD }, { it.file.path }))) {
                val hash = digest(entry.file)
                if (hash == null || !entry.unchanged()) {
                    skipped++
                    continue
                }
                val keep = originals.getOrPut(hash) { entry.file }
                if (keep != entry.file) entries[entry.file] = entry.copy(kind = Kind.DUPLICATE, keep = keep)
            }
        }
        return Report(entries.values.sortedByDescending { it.bytes }, skipped)
    }

    private suspend fun digest(file: File): List<Byte>? = try {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                hash.update(buffer, 0, count)
            }
        }
        hash.digest().toList()
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private fun Entry.unchanged() = file.isFile && file.canonicalFile == file &&
        file.length() == bytes && file.lastModified() == modified

    fun canRemove(entry: Entry) = entry.file !in playback && when (entry.kind) {
        Kind.DUPLICATE, Kind.CACHE, Kind.UNTRACKED -> true
        Kind.INCOMPLETE -> entry.file.under(downloads)
        else -> false
    }

    suspend fun remove(entry: Entry, idle: () -> Boolean = { true }): Boolean {
        val file = entry.file
        return try {
            val kind = classify(file)
            if (!canRemove(entry) || !entry.unchanged()) return false
            when (entry.kind) {
                Kind.DUPLICATE -> {
                    val keep = entry.keep ?: return false
                    if (kind != Kind.DOWNLOAD && kind != Kind.UNTRACKED) return false
                    if (keep == file || keep.canonicalFile != keep || !keep.isFile || keep.length() != entry.bytes) return false
                    val retained = Entry(keep, entry.bytes, keep.lastModified(), Kind.DOWNLOAD)
                    val hash = digest(keep) ?: return false
                    if (digest(file) != hash || !retained.unchanged()) return false
                }
                Kind.CACHE, Kind.UNTRACKED -> if (kind != entry.kind) return false
                Kind.INCOMPLETE -> if (kind != entry.kind || !file.under(downloads)) return false
                else -> return false
            }
            currentCoroutineContext().ensureActive()
            idle() && entry.unchanged() && file.delete()
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
