package org.oxycblt.auxio.music

import android.net.Uri
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Only explicitly requested text queries are sent. Never upload audio or file paths. */
internal object MetadataLookup {
    data class Candidate(val title: String, val artist: String, val album: String,
        val durationMs: Long, val date: String, val country: String, val releaseId: String)

    private val lock = Mutex()
    private var lastRequest = 0L

    suspend fun search(title: String, artist: String, album: String, durationMs: Long): List<Candidate> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val now = android.os.SystemClock.elapsedRealtime()
                delay((lastRequest + 1100 - now).coerceAtLeast(0))
                lastRequest = android.os.SystemClock.elapsedRealtime()
                fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
                val query = "recording:" + quote(title) +
                    if (artist.isBlank()) "" else " AND artist:" + quote(artist)
                val uri = Uri.parse("https://musicbrainz.org/ws/2/recording/").buildUpon()
                    .appendQueryParameter("query", query)
                    .appendQueryParameter("fmt", "json")
                    .appendQueryParameter("limit", "12").build()
                val connection = URL(uri.toString()).openConnection() as HttpsURLConnection
                try {
                    connection.connectTimeout = 10000
                    connection.readTimeout = 15000
                    connection.instanceFollowRedirects = false
                    connection.setRequestProperty("User-Agent", "FamilyMusicPlayer/1.0 (private family music player)")
                    connection.setRequestProperty("Accept", "application/json")
                    if (connection.responseCode != 200) error("HTTP " + connection.responseCode)
                    val data = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    parse(data, album, durationMs)
                } finally {
                    connection.disconnect()
                }
            }
        }

    internal fun parse(data: String, album: String, durationMs: Long): List<Candidate> {
        val recordings = JSONObject(data).optJSONArray("recordings") ?: return emptyList()
        val results = mutableListOf<Candidate>()
        for (i in 0 until recordings.length()) {
            val record = recordings.getJSONObject(i)
            val title = record.optString("title")
            if (title.isBlank()) continue
            val credits = record.optJSONArray("artist-credit")
            val artist = buildString {
                if (credits != null) for (j in 0 until credits.length()) {
                    val credit = credits.optJSONObject(j) ?: continue
                    append(credit.optString("name", credit.optJSONObject("artist")?.optString("name").orEmpty()))
                    append(credit.optString("joinphrase"))
                }
            }
            val length = record.optLong("length", 0)
            val releases = record.optJSONArray("releases")
            if (releases == null || releases.length() == 0) {
                results.add(Candidate(title, artist, "", length, "", "", ""))
            } else for (j in 0 until minOf(releases.length(), 30)) {
                val release = releases.getJSONObject(j)
                results.add(Candidate(title, artist, release.optString("title"), length,
                    release.optString("date"), release.optString("country"), release.optString("id")))
            }
        }
        return results.distinctBy { listOf(it.title,it.artist,it.album,it.date,it.country,it.durationMs) }
            .sortedWith(compareBy<Candidate> { if (album.isNotBlank() && it.album.equals(album, true)) 0 else 1 }
                .thenBy { if (durationMs > 0 && it.durationMs > 0) kotlin.math.abs(it.durationMs-durationMs) else Long.MAX_VALUE })
            .take(25)
    }
}
