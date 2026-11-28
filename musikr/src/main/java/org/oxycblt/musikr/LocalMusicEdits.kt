package org.oxycblt.musikr

import android.content.Context
import android.net.Uri
import org.json.JSONObject

/** Local display corrections. Audio files and original track identifiers are never changed. */
data class LocalMusicEdits(val title: String? = null, val album: String? = null, val artist: String? = null, val albumOrder: Int? = null) {
    companion object {
        private fun prefs(context: Context) =
            context.getSharedPreferences("family_music_edits", Context.MODE_PRIVATE)

        private fun key(uri: Uri, uid: Music.UID) = "$uid|$uri"

        fun read(context: Context, uri: Uri, uid: Music.UID): LocalMusicEdits {
            val raw = prefs(context).getString(key(uri, uid), null) ?: return LocalMusicEdits()
            return try {
                val json = JSONObject(raw)
                fun field(name: String) = if (json.has(name)) json.getString(name) else null
                LocalMusicEdits(field("title"), field("album"), field("artist"), json.optInt("albumOrder", 0).takeIf { it > 0 })
            } catch (_: org.json.JSONException) {
                LocalMusicEdits()
            }
        }

        fun isApproved(context: Context, song: PendingMusic): Boolean =
            prefs(context).getBoolean("approved:" + key(song.uri, song.uid), false)

        fun approve(context: Context, changes: Map<PendingMusic, LocalMusicEdits>): Boolean =
            saveAll(context, changes.mapKeys { (song, _) -> song.uri to song.uid }, approve = true)

        fun save(context: Context, uri: Uri, uid: Music.UID, edits: LocalMusicEdits): Boolean =
            saveAll(context, mapOf((uri to uid) to edits))

        /** Apply a whole edit operation in a single preference transaction. */
        fun saveAll(
            context: Context,
            changes: Map<Pair<Uri, Music.UID>, LocalMusicEdits>,
            approve: Boolean = false,
        ): Boolean {
            val editor = prefs(context).edit()
            for ((identity, edits) in changes) {
                val key = key(identity.first, identity.second)
                if (approve) editor.putBoolean("approved:" + key, true)
                if (edits == LocalMusicEdits()) {
                    editor.remove(key)
                    continue
                }
                val json = JSONObject()
                edits.title?.let { json.put("title", it) }
                edits.album?.let { json.put("album", it) }
                edits.artist?.let { json.put("artist", it) }
                edits.albumOrder?.let { json.put("albumOrder", it) }
                editor.putString(key, json.toString())
            }
            return editor.commit()
        }
    }
}
