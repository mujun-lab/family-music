package org.oxycblt.auxio.music

import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.oxycblt.auxio.R
import org.oxycblt.musikr.LocalMusicExclusions
import org.oxycblt.musikr.LocalMusicEdits
import org.oxycblt.musikr.PendingMusic
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.tag.Name

internal fun Song.exclusionEntry() = LocalMusicExclusions.entry(uri, uid, name.raw,
    artists.mapNotNull { (it.name as? Name.Known)?.raw }.joinToString(" / "),
    (album.name as? Name.Known)?.raw.orEmpty(), path.name.orEmpty())

internal fun PendingMusic.exclusionEntry(context: Context): LocalMusicExclusions.Entry {
    val old = LocalMusicEdits.read(context, uri, uid)
    return LocalMusicExclusions.entry(uri, uid, old.title ?: title, old.artist ?: artist,
        old.album ?: album, fileName)
}

internal fun confirmExcludeMusic(context: Context, entries: List<LocalMusicExclusions.Entry>, onSaved: () -> Unit): AlertDialog {
    val unique = entries.distinctBy { it.key }
    return MaterialAlertDialogBuilder(context)
        .setTitle(R.string.family_exclude)
        .setMessage(context.getString(R.string.family_exclude_confirm, unique.size))
        .setNegativeButton(R.string.lbl_cancel, null)
        .setPositiveButton(R.string.family_exclude) { _, _ ->
            if (LocalMusicExclusions.exclude(context, unique)) {
                Toast.makeText(context, context.getString(R.string.family_excluded_count, unique.size), Toast.LENGTH_SHORT).show()
                onSaved()
            } else Toast.makeText(context, R.string.family_edit_failed, Toast.LENGTH_LONG).show()
        }.show()
}

internal fun showExcludedMusic(context: Context, onRestored: () -> Unit) {
    val entries = LocalMusicExclusions.list(context)
    if (entries.isEmpty()) {
        MaterialAlertDialogBuilder(context).setTitle(R.string.family_excluded_title)
            .setMessage(R.string.family_excluded_empty).setPositiveButton(R.string.lbl_ok, null).show()
        return
    }
    val selected = BooleanArray(entries.size)
    val labels = entries.map { listOf(it.title, it.artist, it.album, it.fileName).filter(String::isNotBlank).joinToString(" / ") }
    val dialog = MaterialAlertDialogBuilder(context)
        .setTitle(context.getString(R.string.family_excluded_count, entries.size))
        .setMultiChoiceItems(labels.toTypedArray(), selected) { _, i, checked -> selected[i] = checked }
        .setNegativeButton(R.string.lbl_cancel, null)
        .setNeutralButton(R.string.family_restore_all, null)
        .setPositiveButton(R.string.family_restore_selected, null)
        .create()
    dialog.setOnShowListener {
        fun restore(chosen: List<LocalMusicExclusions.Entry>) {
            if (chosen.isEmpty()) {
                Toast.makeText(context, R.string.family_bulk_choose_songs, Toast.LENGTH_SHORT).show()
                return
            }
            MaterialAlertDialogBuilder(context).setTitle(R.string.family_restore_selected)
                .setMessage(context.getString(R.string.family_restore_confirm, chosen.size))
                .setNegativeButton(R.string.lbl_cancel, null)
                .setPositiveButton(R.string.family_restore_selected) { _, _ ->
                    if (LocalMusicExclusions.restore(context, chosen)) {
                        dialog.dismiss()
                        onRestored()
                        Toast.makeText(context, context.getString(R.string.family_restored_count, chosen.size), Toast.LENGTH_SHORT).show()
                    } else Toast.makeText(context, R.string.family_edit_failed, Toast.LENGTH_LONG).show()
                }.show()
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { restore(entries.filterIndexed { i, _ -> selected[i] }) }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { restore(entries) }
    }
    dialog.show()
}
