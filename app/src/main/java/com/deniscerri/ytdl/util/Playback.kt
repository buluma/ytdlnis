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
