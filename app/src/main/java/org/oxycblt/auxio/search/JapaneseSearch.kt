package org.oxycblt.auxio.search

import java.text.Normalizer
import java.util.Locale

internal object JapaneseSearch {
    fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .map { if (it in '\u30a1'..'\u30f6' || it in '\u30fd'..'\u30fe') it - 0x60 else it }
            .joinToString("")
            .filterNot { it.isWhitespace() || it == '・' || it == '･' }

    // Preserve Japanese dakuten and handakuten; Latin accents can be ignored as before.
    fun withoutLatinAccents(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD)
            .filterNot { it in '\u0300'..'\u036f' }
            .let { Normalizer.normalize(it, Normalizer.Form.NFC) }

    fun matches(value: String?, query: String): Boolean {
        if (value == null || query.isEmpty()) return false
        val normalized = normalize(value)
        return normalized.contains(query) ||
            withoutLatinAccents(normalized).contains(withoutLatinAccents(query))
    }
}
