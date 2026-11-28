package org.oxycblt.auxio.music

import android.content.Context
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.oxycblt.auxio.R
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.LocalMusicEdits
import org.oxycblt.musikr.tag.Name
import android.widget.Toast

/** Null fields mean no change, never erase an existing tag. */
internal data class BulkMusicChange(val artist: String?, val album: String?) {
    fun applyTo(old: LocalMusicEdits) = old.copy(
        artist = artist ?: old.artist, album = album ?: old.album
    )
}

internal fun showBulkMusicEditor(
    context: Context,
    count: Int,
    artists: List<String>,
    albums: List<String>,
    importing: Boolean = false,
    save: (BulkMusicChange) -> Boolean,
): AlertDialog {
    val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val pad = (16 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
    }
    column.addView(TextView(context).apply {
        text = context.getString(R.string.family_bulk_help, count)
        textSize = 16f
    })
    fun field(label: Int, values: List<String>): Pair<CheckBox, TextInputEditText> {
        val checkbox = CheckBox(context).apply {
            text = context.getString(label)
            textSize = 18f
        }
        val wrapper = TextInputLayout(context).apply {
            hint = context.getString(label)
            isEnabled = false
        }
        val input = TextInputEditText(wrapper.context).apply {
            setSingleLine(true)
            textSize = 20f
            setText(values.distinct().singleOrNull().orEmpty())
        }
        wrapper.addView(input)
        column.addView(checkbox)
        column.addView(wrapper)
        checkbox.setOnCheckedChangeListener { _, checked -> wrapper.isEnabled = checked }
        return checkbox to input
    }
    val (artistCheck, artist) = field(R.string.lbl_artists, artists)
    val (albumCheck, album) = field(R.string.lbl_album, albums)
    val dialog = MaterialAlertDialogBuilder(context)
        .setTitle(R.string.family_bulk_edit)
        .setView(ScrollView(context).apply { addView(column) })
        .setNegativeButton(R.string.lbl_cancel, null)
        .setPositiveButton(if (importing) R.string.family_import_confirm else R.string.lbl_save, null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (!artistCheck.isChecked && !albumCheck.isChecked && !importing) {
                Toast.makeText(context, R.string.family_bulk_choose_field, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val artistValue = artist.text.toString().trim().takeIf { artistCheck.isChecked }
            val albumValue = album.text.toString().trim().takeIf { albumCheck.isChecked }
            if (artistValue != null && artistValue.isBlank()) {
                artist.error = context.getString(R.string.family_edit_required)
                return@setOnClickListener
            }
            if (albumValue != null && albumValue.isBlank()) {
                album.error = context.getString(R.string.family_edit_required)
                return@setOnClickListener
            }
            val change = BulkMusicChange(artistValue, albumValue)
            val summary = listOf(
                context.getString(R.string.family_bulk_confirm, count),
                context.getString(R.string.lbl_artists) + ": " + (artistValue ?: context.getString(R.string.family_bulk_unchanged)),
                context.getString(R.string.lbl_album) + ": " + (albumValue ?: context.getString(R.string.family_bulk_unchanged))
            ).joinToString("\n")
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.family_bulk_edit)
                .setMessage(summary)
                .setNegativeButton(R.string.lbl_cancel, null)
                .setPositiveButton(if (importing) R.string.family_import_confirm else R.string.lbl_save) { _, _ ->
                    if (save(change)) dialog.dismiss()
                }.show()
        }
    }
    dialog.show()
    return dialog
}

internal fun editSelectedMusic(context: Context, songs: List<Song>, onSaved: () -> Unit) {
    val tracks = songs.distinctBy { it.uri to it.uid }
    if (tracks.isEmpty()) return
    showBulkMusicEditor(context, tracks.size,
        tracks.map { it.artists.mapNotNull { a -> (a.name as? Name.Known)?.raw }.joinToString(" / ") },
        tracks.map { (it.album.name as? Name.Known)?.raw.orEmpty() }) { change ->
        val updates = tracks.associate { song ->
            (song.uri to song.uid) to change.applyTo(LocalMusicEdits.read(context, song.uri, song.uid))
        }
        if (!LocalMusicEdits.saveAll(context, updates)) {
            Toast.makeText(context, R.string.family_edit_failed, Toast.LENGTH_LONG).show()
            false
        } else {
            Toast.makeText(context, context.getString(R.string.family_edit_bulk_saved, tracks.size), Toast.LENGTH_SHORT).show()
            onSaved()
            true
        }
    }
}
