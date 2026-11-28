package org.oxycblt.auxio.music

import android.content.Context
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.musikr.LocalMusicEdits
import org.oxycblt.musikr.PendingMusic
import java.util.Locale

/** Staged files are approved only when the user presses a confirm button. */
internal class ImportReview(private val fragment: Fragment, private val model: MusicViewModel) {
    private var dialog: AlertDialog? = null
    private var lookupDialog: AlertDialog? = null
    private var lookupJob: Job? = null

    fun close() {
        lookupJob?.cancel()
        lookupDialog?.dismiss()
        dialog?.dismiss()
        lookupDialog = null
        dialog = null
    }

    fun show(pending: List<PendingMusic>): Boolean {
        if (dialog?.isShowing == true || !fragment.isAdded) return false
        val context = fragment.requireContext()
        if (pending.isEmpty()) {
            Toast.makeText(context, R.string.family_import_none, Toast.LENGTH_SHORT).show()
            return false
        }
        if (pending.size == 1) {
            edit(pending.first())
            return true
        }
        val labels = pending.map { song ->
            val saved = LocalMusicEdits.read(context, song.uri, song.uid)
            listOf(saved.title ?: song.title, saved.artist ?: song.artist, saved.album ?: song.album, song.fileName, formatDuration(song.durationMs))
                .filter { it.isNotBlank() }.joinToString(" / ")
        }
        val checked = BooleanArray(pending.size)
        val picker = MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.family_import_count, pending.size))
            .setMultiChoiceItems(labels.toTypedArray(), checked) { _, i, selected -> checked[i] = selected }
            .setNegativeButton(R.string.family_import_later, null)
            .setNeutralButton(R.string.family_import_more, null)
            .setPositiveButton(R.string.family_bulk_edit_selected, null)
            .create()
        dialog = picker
        picker.setOnShowListener {
            picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val chosen = pending.filterIndexed { i, _ -> checked[i] }
                if (chosen.isEmpty()) {
                    Toast.makeText(context, R.string.family_bulk_choose_songs, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                picker.dismiss()
                if (chosen.size == 1) edit(chosen.first())
                else {
                    val current = chosen.associateWith { LocalMusicEdits.read(context, it.uri, it.uid) }
                    dialog = showBulkMusicEditor(context, chosen.size,
                        chosen.map { current.getValue(it).artist ?: it.artist },
                        chosen.map { current.getValue(it).album ?: it.album },
                        importing = true) { change ->
                        approve(context, chosen.associateWith { song -> change.applyTo(current.getValue(song)) })
                    }
                }
            }
            picker.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val chosen = pending.filterIndexed { i, _ -> checked[i] }
                lookupDialog = MaterialAlertDialogBuilder(context)
                    .setItems(arrayOf(context.getString(R.string.family_import_all_original),
                        context.getString(R.string.family_exclude))) { _, option ->
                        if (option == 1) {
                            if (chosen.isEmpty()) {
                                Toast.makeText(context, R.string.family_bulk_choose_songs, Toast.LENGTH_SHORT).show()
                            } else {
                                lookupDialog = confirmExcludeMusic(context, chosen.map { it.exclusionEntry(context) }) {
                                    picker.dismiss()
                                    model.refresh()
                                }
                            }
                        } else {
                            picker.dismiss()
                            dialog = MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.family_import_confirm_all)
                    .setMessage(context.getString(R.string.family_import_confirm_all_message, pending.size))
                    .setNegativeButton(R.string.lbl_cancel, null)
                    .setPositiveButton(R.string.family_import_confirm) { _, _ ->
                        approve(context, pending.associateWith { LocalMusicEdits.read(context, it.uri, it.uid) })
                    }.show()
                        }
                    }.setNegativeButton(R.string.lbl_cancel, null).show()
            }
        }
        picker.show()
        return true
    }

    private fun approve(context: Context, changes: Map<PendingMusic, LocalMusicEdits>): Boolean {
        if (!LocalMusicEdits.approve(context, changes)) {
            Toast.makeText(context, R.string.family_edit_failed, Toast.LENGTH_LONG).show()
            return false
        }
        Toast.makeText(context, context.getString(R.string.family_import_saved, changes.size), Toast.LENGTH_SHORT).show()
        model.refresh()
        return true
    }

    private fun edit(song: PendingMusic) {
        val context = fragment.requireContext()
        val previous = LocalMusicEdits.read(context, song.uri, song.uid)
        val initialTitle = previous.title ?: song.title
        val initialArtist = previous.artist ?: song.artist
        val initialAlbum = previous.album ?: song.album
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad,pad,pad,pad)
        }
        column.addView(TextView(context).apply {
            text = song.fileName + "\n" + formatDuration(song.durationMs)
            textSize = 14f
        })
        fun field(label: Int, value: String): TextInputEditText {
            val wrapper = TextInputLayout(context).apply { hint = context.getString(label) }
            val input = TextInputEditText(wrapper.context).apply {
                setSingleLine(true)
                textSize = 20f
                setText(value)
            }
            wrapper.addView(input)
            column.addView(wrapper)
            return input
        }
        val title = field(R.string.lbl_name, initialTitle)
        val artist = field(R.string.lbl_artists, initialArtist)
        val album = field(R.string.lbl_album, initialAlbum)
        val search = Button(context).apply { setText(R.string.family_metadata_search) }
        column.addView(search)
        column.addView(TextView(context).apply {
            setText(R.string.family_import_help)
            textSize = 14f
        })
        val editor = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.family_import_review)
            .setView(ScrollView(context).apply { addView(column) })
            .setNegativeButton(R.string.family_import_later, null)
            .setNeutralButton(R.string.family_exclude, null)
            .setPositiveButton(R.string.family_import_confirm, null)
            .create()
        dialog = editor
        search.setOnClickListener {
            val name = title.text.toString().trim()
            if (name.isBlank()) {
                title.error = context.getString(R.string.family_edit_required)
                return@setOnClickListener
            }
            lookupJob?.cancel()
            val waiting = MaterialAlertDialogBuilder(context)
                .setTitle(R.string.family_metadata_search)
                .setMessage(R.string.family_metadata_loading)
                .setNegativeButton(R.string.lbl_cancel) { _, _ -> lookupJob?.cancel() }
                .create()
            waiting.setOnCancelListener { lookupJob?.cancel() }
            lookupDialog = waiting
            waiting.show()
            lookupJob = fragment.viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val candidates = MetadataLookup.search(name, artist.text.toString().trim(),
                        album.text.toString().trim(), song.durationMs)
                    waiting.dismiss()
                    if (!editor.isShowing) return@launch
                    if (candidates.isEmpty()) {
                        Toast.makeText(context, R.string.family_metadata_no_results, Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    val labels = candidates.map { c ->
                        listOf(c.title, c.artist, c.album, c.date, c.country,
                            formatDuration(c.durationMs)).filter { it.isNotBlank() }.joinToString("\n")
                    }
                    lookupDialog = MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.family_metadata_candidates)
                        .setItems(labels.toTypedArray()) { _, i ->
                            val candidate = candidates[i]
                            title.setText(candidate.title)
                            if (candidate.artist.isNotBlank()) artist.setText(candidate.artist)
                            if (candidate.album.isNotBlank()) album.setText(candidate.album)
                        }
                        .setNegativeButton(R.string.lbl_cancel, null)
                        .show()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (editor.isShowing) Toast.makeText(context, R.string.family_metadata_failed, Toast.LENGTH_LONG).show()
                } finally {
                    waiting.dismiss()
                }
            }
        }
        editor.setOnShowListener {
            editor.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                lookupDialog = confirmExcludeMusic(context, listOf(song.exclusionEntry(context))) {
                    editor.dismiss()
                    model.refresh()
                }
            }
            editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val newTitle = title.text.toString().trim()
                if (newTitle.isBlank()) {
                    title.error = context.getString(R.string.family_edit_required)
                    return@setOnClickListener
                }
                fun change(current: String, initial: String, old: String?): String? =
                    if (current == initial) old else current.takeIf { it.isNotBlank() }
                val edits = previous.copy(
                    title = change(newTitle, initialTitle, previous.title),
                    artist = change(artist.text.toString().trim(), initialArtist, previous.artist),
                    album = change(album.text.toString().trim(), initialAlbum, previous.album),
                )
                if (approve(context, mapOf(song to edits))) editor.dismiss()
            }
        }
        editor.setOnDismissListener {
            lookupJob?.cancel()
            lookupDialog?.dismiss()
        }
        editor.show()
    }

    private fun formatDuration(ms: Long): String {
        if (ms <= 0) return ""
        val sec = ms / 1000
        return String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60)
    }
}
