package com.deniscerri.ytdl.ui.more

import android.content.Context
import android.os.Bundle
import android.os.StatFs
import android.os.SystemClock
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.database.DBManager
import com.deniscerri.ytdl.database.dao.QueueHealthRow
import com.deniscerri.ytdl.util.FileUtil
import com.deniscerri.ytdl.util.TemporaryFilesUtil
import com.deniscerri.ytdl.util.WorkerEventBus
import com.deniscerri.ytdl.work.DownloadHealth
import com.deniscerri.ytdl.work.DownloadHealthStore
import com.deniscerri.ytdl.work.guidance
import com.deniscerri.ytdl.work.stalledIds
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DownloadHealthFragment : Fragment(R.layout.fragment_download_health) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val context = requireContext().applicationContext
        view.findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { findNavController().navigateUp() }
        view.findViewById<View>(R.id.health_open).setOnClickListener {
            findNavController().navigate(R.id.downloadQueueMainFragment)
        }
        view.field(R.id.health_errors).apply {
            isVisible = false
            setOnClickListener { findNavController().navigate(R.id.downloadQueueMainFragment, bundleOf("tab" to "Error")) }
        }
        view.findViewById<View>(R.id.health_storage).setOnClickListener {
            findNavController().navigate(R.id.storageManagerFragment)
        }
        view.field(R.id.health_reset).setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setMessage(R.string.health_reset_prompt)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.clear) { _, _ ->
                    DownloadHealthStore.clear(context)
                    renderResults(view, DownloadHealth())
                }.show()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                var rows = emptyList<QueueHealthRow>()
                val firstSeen = mutableMapOf<Long, Long>()
                launch {
                    DBManager.getInstance(context).downloadDao.observeQueueHealth().distinctUntilChanged().collect {
                        rows = it
                        renderQueue(view, rows, firstSeen)
                    }
                }
                while (isActive) {
                    val (health, space) = withContext(Dispatchers.IO) {
                        DownloadHealthStore.read(context) to cacheSpace(context)
                    }
                    renderQueue(view, rows, firstSeen)
                    renderResults(view, health)
                    renderSpace(view, space)
                    delay(3000)
                }
            }
        }
    }

    private fun View.field(id: Int) = findViewById<TextView>(id)

    private fun renderQueue(view: View, rows: List<QueueHealthRow>, firstSeen: MutableMap<Long, Long>) {
        fun count(status: String) = rows.firstOrNull { it.status == status }?.count ?: 0
        val active = rows.mapNotNull { it.activeId }
        val now = SystemClock.elapsedRealtime()
        val progress = WorkerEventBus.latest.value
        firstSeen.keys.retainAll(active.toSet())
        val last = active.associateWith { id ->
            val start = firstSeen.getOrPut(id) { now }
            progress[id]?.reportedAt ?: start
        }
        val silent = stalledIds(last.keys, last, now)
        val queued = count("Queued")
        val paused = count("Paused") + count("QueuedPaused")
        val scheduled = count("Scheduled")
        view.field(R.id.health_status).text = when {
            silent.isNotEmpty() -> getString(R.string.health_stalled, silent.size)
            active.isNotEmpty() -> getString(R.string.health_active, active.size)
            queued > 0 -> getString(R.string.health_waiting, queued)
            paused > 0 -> getString(R.string.paused)
            scheduled > 0 -> getString(R.string.scheduled)
            else -> getString(R.string.health_idle)
        }
        view.field(R.id.health_queue).text = getString(R.string.health_queue, queued, paused, scheduled)
        view.field(R.id.health_silent).isVisible = silent.isNotEmpty()
        view.field(R.id.health_items).apply {
            isVisible = active.isNotEmpty()
            text = rows.filter { it.activeId != null }.sortedByDescending { it.activeId in silent }.joinToString("\n") {
                val id = requireNotNull(it.activeId)
                val label = it.activeTitle?.takeIf(String::isNotBlank) ?: getString(R.string.health_item, id)
                val percent = progress[id]?.progress
                when {
                    id in silent -> getString(R.string.health_no_output, label)
                    percent != null && percent in 0..100 -> getString(R.string.health_progress, label, percent)
                    else -> label
                }
            }
        }
        view.field(R.id.health_errors).apply {
            val errors = count("Error")
            isVisible = errors > 0
            text = getString(R.string.health_errors, errors)
        }
    }

    private fun renderResults(view: View, health: DownloadHealth) {
        val rate = health.failurePercent
        view.field(R.id.health_rate).text = rate?.let { getString(R.string.health_rate, it) } ?: getString(R.string.health_empty)
        view.findViewById<ProgressBar>(R.id.health_rate_bar).apply {
            isVisible = rate != null
            progress = rate ?: 0
        }
        view.field(R.id.health_counts).text = getString(R.string.health_counts, health.outcomes.size - health.failed, health.failed)
        view.field(R.id.health_retries).text = getString(R.string.health_retries, health.retries, health.recovered)
        view.field(R.id.health_reasons_header).isVisible = health.failed > 0
        view.field(R.id.health_reasons).apply {
            isVisible = health.failed > 0
            text = health.failures.entries.sortedByDescending { it.value }.joinToString("\n\n") { (issue, count) ->
                getString(R.string.health_reason, count, getString(issue.guidance() ?: R.string.health_unknown))
            }
        }
        view.field(R.id.health_reset).isVisible = rate != null
    }

    private data class Space(val free: Long, val total: Long)

    private fun cacheSpace(context: Context): Space? {
        val folder = File(FileUtil.getCachePath(context))
        return try {
            val volume = if (folder.exists()) folder else folder.parentFile ?: return null
            val stats = StatFs(volume.path)
            Space(stats.availableBytes, stats.totalBytes).takeIf { it.total > 0 }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun renderSpace(view: View, space: Space?) {
        view.field(R.id.health_free).text = if (space == null) getString(R.string.health_unavailable)
            else getString(R.string.health_free, TemporaryFilesUtil.formatSize(space.free), TemporaryFilesUtil.formatSize(space.total))
        view.findViewById<ProgressBar>(R.id.health_capacity).apply {
            isVisible = space != null
            if (space != null) progress = (100.0 * space.free / space.total).toInt()
        }
        view.field(R.id.health_low).isVisible = space != null && space.free < 1024L * 1024 * 1024
    }
}
