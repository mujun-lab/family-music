package org.oxycblt.musikr

import android.content.Context
import android.net.Uri
import org.json.JSONObject

/** Reversible per-file exclusions, independent of metadata edits and import approval. */
object LocalMusicExclusions {
    data class Entry(val key: String, val title: String, val artist: String, val album: String, val fileName: String)
    private fun prefs(context: Context) = context.getSharedPreferences("family_music_exclusions", Context.MODE_PRIVATE)
    private fun key(uri: Uri, uid: Music.UID) = "$uid|$uri"
    fun contains(context: Context, uri: Uri, uid: Music.UID) = prefs(context).contains(key(uri, uid))
    fun entry(uri: Uri, uid: Music.UID, title: String, artist: String, album: String, fileName: String) =
        Entry(key(uri, uid), title, artist, album, fileName)

    fun exclude(context: Context, entries: List<Entry>): Boolean {
        val editor = prefs(context).edit()
        for (entry in entries) {
            editor.putString(entry.key, JSONObject().apply {
                put("title", entry.title)
                put("artist", entry.artist)
                put("album", entry.album)
                put("fileName", entry.fileName)
            }.toString())
        }
        return editor.commit()
    }

    fun list(context: Context): List<Entry> = prefs(context).all.mapNotNull { (key, value) ->
        runCatching {
            val json = JSONObject(value as String)
            Entry(key, json.optString("title"), json.optString("artist"), json.optString("album"), json.optString("fileName"))
        }.getOrNull()
    }.sortedWith(compareBy<Entry> { it.title }.thenBy { it.fileName })

    fun restore(context: Context, entries: List<Entry>): Boolean {
        val editor = prefs(context).edit()
        entries.forEach { editor.remove(it.key) }
        return editor.commit()
    }
}
