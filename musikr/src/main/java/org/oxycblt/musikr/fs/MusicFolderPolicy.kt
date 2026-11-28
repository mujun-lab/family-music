package org.oxycblt.musikr.fs

/** Keep ordinary device sounds out of the family music library. */
object MusicFolderPolicy {
    private val excluded = setOf(
        "alarms", "notifications", "ringtones", "recordings", "voicerecorder",
        "voice recorder", "voice recordings", "call recordings", "callrecordings",
        "podcasts", "android", "dcim",
        "通知音", "着信音", "アラーム", "録音", "通話録音", "ボイスレコーダー",
    )

    fun isBlockedDirectory(parts: List<String>): Boolean =
        parts.any { it.trim().lowercase() in excluded }

    fun isMusicDirectory(parts: List<String>): Boolean =
        parts.firstOrNull()?.equals("Music", ignoreCase = true) == true &&
            !isBlockedDirectory(parts)

    fun isSelectableDirectory(path: Path): Boolean =
        (path.components.components.isNotEmpty() || path.volume is Volume.ThirdParty) &&
            !isBlockedDirectory(path.components.components)
}
