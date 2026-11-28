package org.oxycblt.auxio.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.oxycblt.auxio.BuildConfig
import org.oxycblt.auxio.R

object FamilyUpdates {
    const val PAGE = "https://mujun-lab.github.io/family-music/"
    private const val LAST = "family_update_last"
    private const val DAY = 86400000L
    private var lastAttempt = 0L

    fun openPage(activity: Activity, privacy: Boolean = false) {
        runCatching {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PAGE + if (privacy) "privacy.html" else "")))
        }.onFailure { Toast.makeText(activity, R.string.family_update_failed, Toast.LENGTH_LONG).show() }
    }

    suspend fun check(activity: AppCompatActivity, manual: Boolean) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        val now = System.currentTimeMillis()
        val last = prefs.getLong(LAST, 0L)
        if (!manual && (!prefs.getBoolean("family_update_auto", true) ||
                now - last in 0 until DAY || now - lastAttempt in 0 until 3600000L)) return
        lastAttempt = now
        if (manual) Toast.makeText(activity, R.string.family_update_checking, Toast.LENGTH_SHORT).show()
        try {
            val (version, name) = withContext(Dispatchers.IO) {
                val conn = URL(PAGE + "latest.json").openConnection() as HttpsURLConnection
                try {
                    conn.connectTimeout = 6000
                    conn.readTimeout = 6000
                    conn.instanceFollowRedirects = false
                    conn.useCaches = false
                    if (conn.responseCode != 200) error("Update endpoint unavailable")
                    val json = conn.inputStream.bufferedReader().use { JSONObject(it.readText().take(16384)) }
                    json.getInt("versionCode") to json.getString("versionName").take(80)
                } finally { conn.disconnect() }
            }
            if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || activity.isFinishing) return
            // Avoid interrupting an existing import or editing dialog.
            if (!manual && !activity.hasWindowFocus() && version > BuildConfig.VERSION_CODE) return
            prefs.edit().putLong(LAST, now).apply()
            if (version > BuildConfig.VERSION_CODE) {
                MaterialAlertDialogBuilder(activity).setTitle(R.string.family_update_title)
                    .setMessage(activity.getString(R.string.family_update_message, name))
                    .setNegativeButton(R.string.family_import_later, null)
                    .setPositiveButton(R.string.family_update_open) { _, _ -> openPage(activity) }.show()
            } else if (manual) Toast.makeText(activity, R.string.family_update_current, Toast.LENGTH_SHORT).show()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (manual && !activity.isFinishing) Toast.makeText(activity, R.string.family_update_failed, Toast.LENGTH_LONG).show()
        }
    }
}
