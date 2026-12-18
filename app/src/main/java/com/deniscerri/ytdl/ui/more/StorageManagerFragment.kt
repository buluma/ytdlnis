package com.deniscerri.ytdl.ui.more

import android.content.Context
import android.os.Bundle
import android.net.Uri
import android.provider.DocumentsContract
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.Button
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.RecyclerView
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.database.DBManager
import com.deniscerri.ytdl.database.repository.DownloadRepository
import com.deniscerri.ytdl.ui.FullscreenPlayer
import com.deniscerri.ytdl.util.FileUtil
import com.deniscerri.ytdl.util.GroupedListUtil
import com.deniscerri.ytdl.util.PlaybackStore
import com.deniscerri.ytdl.util.StorageScan
import com.deniscerri.ytdl.util.StorageScan.Entry
import com.deniscerri.ytdl.util.StorageScan.Kind
import com.deniscerri.ytdl.util.TemporaryFilesUtil
import com.deniscerri.ytdl.util.isPlayableMedia
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class StorageManagerFragment : Fragment(R.layout.fragment_storage_manager) {
    private val categories = linkedMapOf(
        Kind.DUPLICATE to (R.string.storage_duplicates to R.string.storage_duplicate_hint),
        Kind.UNTRACKED to (R.string.storage_untracked to R.string.storage_untracked_hint),
        Kind.INCOMPLETE to (R.string.unfinished_downloads to R.string.storage_partial_hint),
        Kind.RECOVERABLE to (R.string.storage_recoverable to R.string.storage_recoverable_hint),
        Kind.PROTECTED to (R.string.storage_protected to R.string.storage_protected_hint),
        Kind.CACHE to (R.string.storage_cache to R.string.storage_cache_hint),
        Kind.DOWNLOAD to (R.string.storage_recorded to R.string.storage_history_hint)
    )
    private lateinit var rows: RecyclerView
    private lateinit var loading: View
    private lateinit var scanner: StorageScan
    private var report = StorageScan.Report(emptyList(), 0)
    private var selected: Kind? = null
    private var available = 0L
    private var status = R.string.storage_scanning
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = show(null)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        rows = view.findViewById(R.id.storage_rows)
        loading = view.findViewById(R.id.storage_loading)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
        view.findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener {
            if (selected == null) findNavController().navigateUp() else show(null)
        }
        selected = savedInstanceState?.getString("category")?.let { Kind.valueOf(it) }
        scan()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("category", selected?.name)
    }

    private fun scan() {
        val context = requireContext().applicationContext
        loading.isVisible = true
        status = R.string.storage_scanning
        report = StorageScan.Report(emptyList(), 0)
        show(selected)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val (source, result, free) = withContext(Dispatchers.IO) {
                    val source = storageSource(context)
                    Triple(source, source.scan(), context.filesDir.usableSpace)
                }
                available = free
                scanner = source
                report = result
                status = R.string.storage_scope
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("StorageManager", "Scan failed: ${e.javaClass.simpleName}")
                status = R.string.storage_failed
            }
            loading.isVisible = false
            show(selected)
        }
    }

    private fun show(kind: Kind?) {
        selected = kind
        back.isEnabled = kind != null
        rows.adapter = StorageRows(kind)
    }

    private fun size(bytes: Long) = if (bytes == 1L) "1 B" else TemporaryFilesUtil.formatSize(bytes)

    private class Holder(view: View) : RecyclerView.ViewHolder(view)

    private inner class StorageRows(private val kind: Kind?) : RecyclerView.Adapter<Holder>() {
        private val groups = report.files.groupBy { it.kind }
        private val totals = groups.mapValues { (_, files) -> files.sumOf { it.bytes } }
        private val files = if (kind == null) report.files else groups[kind].orEmpty()
        private val keys = categories.keys.toList()

        override fun getItemCount() = 1 + when {
            status != R.string.storage_scope -> 0
            kind == null -> keys.size
            else -> files.size
        }

        override fun getItemViewType(position: Int) =
            if (position == 0) R.layout.storage_summary else R.layout.storage_row

        override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
            Holder(layoutInflater.inflate(type, parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val view = holder.itemView
            if (position == 0) return bindHeader(view)
            val title = view.findViewById<TextView>(R.id.storage_title)
            val detail = view.findViewById<TextView>(R.id.storage_detail)
            val bytes = view.findViewById<TextView>(R.id.storage_bytes)
            view.background = GroupedListUtil.background(view.context, position == 1, position == itemCount - 1)
            if (kind == null) {
                val key = keys[position - 1]
                title.setText(categories.getValue(key).first)
                val count = groups[key].orEmpty().size
                detail.text = resources.getQuantityString(R.plurals.storage_files, count, count)
                bytes.text = size(totals[key] ?: 0L)
                view.setOnClickListener { show(key) }
            } else {
                val entry = files[position - 1]
                title.text = entry.file.name
                detail.text = entry.file.parent
                bytes.text = size(entry.bytes)
                view.setOnClickListener { review(entry) }
            }
        }

        private fun bindHeader(view: View) {
            val ready = status == R.string.storage_scope
            val total = files.sumOf { it.bytes }
            view.findViewById<TextView>(R.id.storage_caption).setText(
                if (kind == null) R.string.storage_total else categories.getValue(kind).first
            )
            view.findViewById<TextView>(R.id.storage_size).text = if (ready) size(total) else "—"
            view.findViewById<TextView>(R.id.storage_breakdown).text = when {
                !ready -> getString(status)
                kind != null -> resources.getQuantityString(R.plurals.storage_files, files.size, files.size)
                else -> getString(R.string.storage_overview, size(totals[Kind.DUPLICATE] ?: 0L), size(totals[Kind.CACHE] ?: 0L))
            }
            view.findViewById<TextView>(R.id.storage_hint).text = buildString {
                if (ready && kind == null) appendLine(getString(R.string.storage_free, size(available)))
                if (ready) append(getString(if (kind == null) status else categories.getValue(kind).second))
                if (report.skipped > 0) append("\n" + getString(R.string.storage_skipped, report.skipped))
            }
            view.findViewById<Button>(R.id.storage_action).apply {
                val cleanup = kind == Kind.CACHE && files.isNotEmpty()
                isVisible = !loading.isVisible && (kind == null || cleanup || !ready)
                text = if (cleanup) getString(R.string.storage_clear, size(total)) else getString(R.string.storage_scan)
                setOnClickListener {
                    if (!cleanup) scan()
                    else MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.storage_cache)
                        .setMessage(getString(R.string.clear_temporary_files_confirm, size(total)))
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.clear) { _, _ -> remove(files) }.show()
                }
            }
        }
    }

    private fun review(entry: Entry) {
        val deletable = scanner.canRemove(entry)
        val message = listOfNotNull(
            entry.file.path, size(entry.bytes), entry.keep?.let { getString(R.string.storage_keep, it.path) },
            if (deletable) getString(R.string.storage_delete_confirm) else null
        ).joinToString("\n\n")
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(entry.file.name)
            .setMessage(message)
            .setNegativeButton(R.string.cancel, null)
        if (deletable) dialog.setPositiveButton(R.string.storage_delete) { _, _ -> remove(listOf(entry)) }
        if (entry.kind == Kind.PROTECTED) {
            dialog.setNeutralButton(R.string.download_queue) { _, _ -> findNavController().navigate(R.id.downloadQueueMainFragment) }
        } else if (entry.kind != Kind.CACHE && entry.kind != Kind.INCOMPLETE) {
            dialog.setNeutralButton(R.string.open_file) { _, _ -> FullscreenPlayer.openDownload(requireActivity(), entry.file.path) }
        }
        dialog.show()
    }

    private fun remove(files: List<Entry>) {
        if (loading.isVisible) return
        val context = requireContext().applicationContext
        loading.isVisible = true
        rows.isVisible = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val removed = withContext(Dispatchers.IO) {
                    val db = DBManager.getInstance(context)
                    fun idle() = db.downloadDao.getDownloadsCountByStatus(listOf("Active")) == 0 &&
                        db.terminalDao.getActiveTerminalsCount() == 0
                    if (!idle()) return@withContext null
                    val fresh = storageSource(context)
                    files.filter { entry ->
                        fresh.remove(entry, ::idle).also { deleted ->
                            if (deleted && entry.kind != Kind.CACHE) FileUtil.scanMedia(listOf(entry.file.path), context)
                        }
                    }
                }
                val message = when {
                    removed == null -> getString(R.string.storage_busy)
                    removed.isEmpty() -> getString(R.string.storage_changed)
                    else -> getString(R.string.storage_deleted, removed.size, files.size, size(removed.sumOf { it.bytes }))
                }
                Snackbar.make(requireView(), message, Snackbar.LENGTH_LONG).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("StorageManager", "Cleanup failed: ${e.javaClass.simpleName}")
                Snackbar.make(requireView(), R.string.storage_changed, Snackbar.LENGTH_LONG).show()
            } finally {
                rows.isVisible = true
                loading.isVisible = false
            }
            scan()
        }
    }
}

private fun storageSource(context: Context): StorageScan {
    val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    val db = DBManager.getInstance(context)
    val folders = listOf(
        "music_path" to FileUtil.getDefaultAudioPath(),
        "video_path" to FileUtil.getDefaultVideoPath(),
        "command_path" to FileUtil.getDefaultCommandPath()
    ).flatMap { (key, fallback) ->
        listOf(fallback, prefs.getString(key, "").orEmpty())
    }.filter { it.isNotBlank() && !FileUtil.isForeignProvider(it) }
        .map { File(FileUtil.formatPath(it)) }.distinct()
    val history = db.historyDao.getHistoryIDsSortedByTime("", "", "", "DESC")
        .flatMap { it.downloadPath }.mapNotNullTo(mutableSetOf(), ::localFile)
    val protectedIds = db.downloadDao.getIDsByStatus(DownloadRepository.Status.values().map { it.name }).toSet()
    val queue = PlaybackStore(context).queue.paths.mapNotNullTo(mutableSetOf(), ::localFile)
    return StorageScan(folders, history, File(FileUtil.getCachePath(context)), protectedIds, queue) { file ->
        isPlayableMedia(MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()))
    }
}

private fun localFile(path: String): File? {
    if (path.startsWith("/")) return File(path)
    val uri = Uri.parse(path)
    if (uri.authority != "com.android.externalstorage.documents") return null
    val id = try {
        DocumentsContract.getDocumentId(uri)
    } catch (_: IllegalArgumentException) {
        return null
    }
    val volume = id.substringBefore(':')
    if (volume.isBlank() || ':' !in id) return null
    val root = if (volume == "primary") File(FileUtil.formatPath("primary:")) else File("/storage", volume)
    return File(root, id.substringAfter(':'))
}
