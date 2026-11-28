package org.oxycblt.auxio.ui

import android.content.Context
import android.content.res.Configuration
import androidx.preference.PreferenceManager

object FamilyTextSize {
    const val KEY = "family_text_size"
    val scales = listOf(1f, 1.2f, 1.4f)

    fun selected(context: Context): Int =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getInt(KEY, 0).coerceIn(scales.indices)

    fun save(context: Context, index: Int): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putInt(KEY, index.coerceIn(scales.indices)).commit()

    fun wrap(context: Context): Context {
        val scale = maxOf(context.resources.configuration.fontScale, scales[selected(context)])
        if (scale == context.resources.configuration.fontScale) return context
        return context.createConfigurationContext(Configuration().apply { fontScale = scale })
    }
}
