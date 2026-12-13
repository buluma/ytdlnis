package com.deniscerri.ytdl.util

internal fun isPlayableMedia(mime: String?): Boolean =
    mime?.startsWith("video/") == true || mime?.startsWith("audio/") == true
