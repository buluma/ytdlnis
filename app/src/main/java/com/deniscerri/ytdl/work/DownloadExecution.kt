package com.deniscerri.ytdl.work

import android.content.SharedPreferences
import com.deniscerri.ytdl.core.RuntimeManager
import com.deniscerri.ytdl.core.models.ExecuteException
import com.deniscerri.ytdl.core.models.ExecuteResponse
import com.deniscerri.ytdl.database.enums.DownloadType
import com.deniscerri.ytdl.database.models.DownloadItem
import com.deniscerri.ytdl.util.FileUtil
import com.deniscerri.ytdl.util.extractors.ytdlp.YTDLPUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal class DownloadExecution(private val item: DownloadItem, private val ytdlp: YTDLPUtil) {
    var request = ytdlp.buildYTDLRequest(item)
        private set
    var command = ytdlp.parseYTDLRequestString(request)
        private set
    var retries = 0
        private set

    private fun recoveryEnabled(preferences: SharedPreferences) =
        preferences.getBoolean("download_recovery", true) &&
            item.type != DownloadType.command && item.extraCommands.isBlank() &&
            !item.url.endsWith(".txt") && !preferences.getBoolean("no_part", false) &&
            preferences.getString("retries", "").isNullOrBlank() &&
            preferences.getString("fragment_retries", "").isNullOrBlank()

    suspend fun run(
        preferences: SharedPreferences,
        active: () -> Boolean,
        onRetry: (Int, Boolean) -> Unit,
        report: (Int, String) -> Unit
    ): ExecuteResponse {
        val enabled = recoveryEnabled(preferences)
        val processId = item.id.toString()
        RuntimeManager.getInstance().destroyProcessById(processId)
        return recoverDownload(enabled, request.cachedInfoFile != null, active, { seconds, refresh ->
            onRetry(seconds, refresh)
            delay(seconds * 1000L)
            retries++
        }) { refresh ->
            if (retries > 0) {
                FileUtil.deleteConfigFiles(request)
                request = ytdlp.buildYTDLRequest(item, refreshInfo = refresh)
                command = ytdlp.parseYTDLRequestString(request)
                if (!active()) throw CancellationException("Download stopped")
            }
            val output = DownloadErrorOutput()
            try {
                RuntimeManager.getInstance().execute(
                    request = request,
                    processId = processId,
                    redirectErrorStream = true,
                    usingCacheDir = true
                ) { progress, _, line ->
                    output.accept(line)
                    report(progress.toInt(), line)
                }
            } catch (failure: ExecuteException) {
                throw output.failure(failure)
            }
        }
    }
}
