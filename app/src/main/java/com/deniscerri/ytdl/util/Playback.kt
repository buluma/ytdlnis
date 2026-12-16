package com.deniscerri.ytdl.util

internal fun isPlayableMedia(mime: String?): Boolean =
    mime?.startsWith("video/") == true || mime?.startsWith("audio/") == true

internal fun resumePosition(position: Long, duration: Long): Long =
    if (position in 1 until duration) position else 0L

internal fun miniPlayerSize(maxWidth: Int, maxHeight: Int, videoRatio: Float): Pair<Int, Int> {
    val ratio = if (videoRatio > 0) videoRatio else 16f / 9
    val width = minOf(maxWidth, (maxHeight * ratio).toInt()).coerceAtLeast(1)
    return width to (width / ratio).toInt().coerceIn(1, maxHeight)
}

internal fun cachedPreviewUrls(urls: String, createdSeconds: Long, nowSeconds: Long): List<String> =
    if (nowSeconds - createdSeconds in 0L until 3600L) urls.lines().filterNot { it.isBlank() }
    else emptyList()

internal fun keepAudioOnStop(enabled: Boolean, interactive: Boolean, locked: Boolean): Boolean =
    enabled && (!interactive || locked)

// Only the most recent request should run when Android finishes binding the player.
internal class PlaybackBinding(
    private val bind: () -> Boolean,
    private val unbind: () -> Unit
) {
    private var needsUnbind = false
    private var retryOnOpen = false
    private var available: Boolean? = null
    private var pending: ((Boolean) -> Unit)? = null

    fun start() {
        retryOnOpen = false
        available = null
        // Android tracks the connection even if bindService returns false.
        needsUnbind = true
        if (!bind()) failed()
    }

    fun open(request: (Boolean) -> Unit) {
        if (retryOnOpen) start()
        val ready = available
        if (ready == null) pending = request else request(ready)
    }

    fun connected() = complete(true)

    fun failed() {
        release()
        complete(false)
    }

    fun died() {
        // Let this request fall back. Retry on demand, never in a callback loop.
        retryOnOpen = true
        failed()
    }

    fun release() {
        if (!needsUnbind) return
        needsUnbind = false
        unbind()
    }

    fun disconnected() {
        if (needsUnbind) available = null
    }

    fun cancel() {
        pending = null
    }

    private fun complete(ready: Boolean) {
        available = ready
        val request = pending
        pending = null
        request?.invoke(ready)
    }
}
