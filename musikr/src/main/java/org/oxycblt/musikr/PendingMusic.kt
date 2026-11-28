package org.oxycblt.musikr

import android.net.Uri

/** A local file's metadata before the user has accepted it into the library. */
data class PendingMusic(
    val uri: Uri, val uid: Music.UID, val fileName: String,
    val title: String, val album: String, val artist: String,
    val durationMs: Long,
)
