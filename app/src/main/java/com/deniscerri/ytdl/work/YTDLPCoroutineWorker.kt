package com.deniscerri.ytdl.work

import android.app.ActivityManager
import android.content.Context
import androidx.preference.PreferenceManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.deniscerri.ytdl.services.BgUtilsPoTokenGeneratorService
import com.deniscerri.ytdl.util.BgUtilsPoTokenGeneratorUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

abstract class YTDLPCoroutineWorker(
    private val context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    abstract suspend fun runWork(): Result

    override suspend fun doWork(): Result {
        val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
        val useBgUtilPoTokenServer = sharedPreferences.getBoolean("use_bgutils_potoken_generator", false)
        val bgUtilsMethod = sharedPreferences.getString("bgutils_potoken_method", "server")

        val requiresServer = useBgUtilPoTokenServer && bgUtilsMethod == "server"

        return try {
            if (!requiresServer) return runWork()
            withTokenServer(
                acquire = { BgUtilsPoTokenGeneratorUtil.acquireServer(context) },
                release = { BgUtilsPoTokenGeneratorUtil.releaseServer(context) }
            ) {
                if (waitForServerReady(timeoutMs = 10000)) runWork() else Result.retry()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure()
        }
    }

    private suspend fun waitForServerReady(timeoutMs: Long): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            if (BgUtilsPoTokenGeneratorUtil.isServerAlive()) return true
            delay(500)
        }
        return false
    }
}