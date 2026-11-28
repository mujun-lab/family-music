/*
 * Copyright (c) 2022 Auxio Project
 * SongDetailDialog.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.detail

import android.os.Bundle
import android.view.LayoutInflater
import android.text.InputType
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.RadioGroup
import android.widget.RadioButton
import android.widget.TextView
import android.view.View
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.musikr.LocalMusicEdits
import org.oxycblt.musikr.tag.Name
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import org.oxycblt.auxio.music.MetadataLookup
import android.widget.Button
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import dagger.hilt.android.AndroidEntryPoint
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.DialogSongDetailBinding
import org.oxycblt.auxio.detail.list.SongProperty
import org.oxycblt.auxio.detail.list.SongPropertyAdapter
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.ui.ViewBindingMaterialDialogFragment
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * A [ViewBindingMaterialDialogFragment] that shows information about a Song.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class SongDetailDialog : ViewBindingMaterialDialogFragment<DialogSongDetailBinding>() {
    private val detailModel: DetailViewModel by activityViewModels()
    private val musicModel: MusicViewModel by activityViewModels()
    // Information about what song to display is initially within the navigation arguments
    // as a UID, as that is the only safe way to parcel an song.
    private val args: SongDetailDialogArgs by navArgs()
    private val detailAdapter = SongPropertyAdapter()

    override fun onCreateBinding(inflater: LayoutInflater) =
        DialogSongDetailBinding.inflate(inflater)

    override fun onConfigDialog(builder: AlertDialog.Builder) {
        super.onConfigDialog(builder)
        builder.setTitle(R.string.lbl_props)
            .setPositiveButton(R.string.lbl_ok, null)
            .setNeutralButton(R.string.family_edit_info) { _, _ -> }
    }

    override fun onBindingCreated(binding: DialogSongDetailBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)
        binding.detailProperties.adapter = detailAdapter
        // DetailViewModel handles most initialization from the navigation argument.
        detailModel.setSong(args.songUid)
        detailModel.toShow.consume()
        collectImmediately(detailModel.currentSong, ::updateSong)
        collectImmediately(detailModel.currentSongProperties, ::updateSongProperties)
    }

    override fun onStart() {
        super.onStart()
        (requireDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEUTRAL)
            .setOnClickListener { detailModel.currentSong.value?.let(::editInfo) }
    }

    private fun editInfo(song: Song) {
        val context = requireContext()
        val previous = LocalMusicEdits.read(context, song.uri, song.uid)
        val density = context.resources.displayMetrics.density
        val padding = (20 * density).toInt()
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        fun field(label: Int, value: String): TextInputEditText {
            val wrapper = TextInputLayout(context).apply { hint = context.getString(label) }
            val input = TextInputEditText(wrapper.context).apply {
                setSingleLine(true)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                textSize = 20f
                setText(value)
            }
            wrapper.addView(input)
            column.addView(wrapper)
            return input
        }
        val oldTitle = song.name.raw
        val oldAlbum = (song.album.name as? Name.Known)?.raw.orEmpty()
        fun artistName(track: Song) =
            track.artists.mapNotNull { (it.name as? Name.Known)?.raw }.joinToString(" / ")
        val oldArtist = artistName(song)
        val title = field(R.string.lbl_name, oldTitle)
        val album = field(R.string.lbl_album, oldAlbum)
        val artist = field(R.string.lbl_artists, oldArtist)
        val search = Button(context).apply { setText(R.string.family_metadata_search) }
        column.addView(search)
        val scroll = ScrollView(context).apply { addView(column) }
        fun save(changes: Map<Song, LocalMusicEdits>): Boolean {
            if (!LocalMusicEdits.saveAll(context, changes.mapKeys { (track, _) -> track.uri to track.uid })) {
                Toast.makeText(context, R.string.family_edit_failed, Toast.LENGTH_LONG).show()
                return false
            }
            musicModel.refresh()
            val message = if (changes.size > 1)
                context.getString(R.string.family_edit_bulk_saved, changes.size)
            else context.getString(R.string.family_edit_saved)
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            return true
        }
        val editor = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.family_edit_info)
            .setMessage(R.string.family_edit_local_only)
            .setView(scroll)
            .setNegativeButton(R.string.lbl_cancel, null)
            .setNeutralButton(R.string.family_edit_reset, null)
            .setPositiveButton(R.string.lbl_save, null)
            .create()
        var lookupJob: kotlinx.coroutines.Job? = null
        var lookupDialog: AlertDialog? = null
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
            lookupJob = viewLifecycleOwner.lifecycleScope.launch {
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
                        val seconds = c.durationMs / 1000
                        listOf(c.title, c.artist, c.album, c.date, c.country,
                            if (seconds > 0) String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60) else "")
                            .filter { it.isNotBlank() }.joinToString("\n")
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
        editor.setOnDismissListener {
            lookupJob?.cancel()
            lookupDialog?.dismiss()
        }
        editor.setOnShowListener {
            editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val newTitle = title.text.toString().trim()
                val newAlbum = album.text.toString().trim()
                val newArtist = artist.text.toString().trim()
                if (newTitle.isBlank()) {
                    title.error = context.getString(R.string.family_edit_required)
                    return@setOnClickListener
                }
                val edits = LocalMusicEdits(
                    if (newTitle == oldTitle) previous.title else newTitle,
                    if (newAlbum == oldAlbum) previous.album else newAlbum.takeIf { it.isNotBlank() },
                    if (newArtist == oldArtist) previous.artist else newArtist.takeIf { it.isNotBlank() },
                    albumOrder = previous.albumOrder,
                )
                val albumTracks = (song.album.songs + song).distinctBy { it.uid }
                val sameArtistTracks = albumTracks.filter { artistName(it) == oldArtist }
                val changeAlbum = newAlbum != oldAlbum && newAlbum.isNotBlank()
                val changeArtist = newArtist != oldArtist && newArtist.isNotBlank()

                fun finish(albumTargets: List<Song>, artistTargets: List<Song>) {
                    val changes = linkedMapOf(song to edits)
                    fun current(track: Song) = changes[track]
                        ?: LocalMusicEdits.read(context, track.uri, track.uid)
                    albumTargets.filter { it.uid != song.uid }.forEach { track ->
                        changes[track] = current(track).copy(album = newAlbum)
                    }
                    artistTargets.filter { it.uid != song.uid }.forEach { track ->
                        changes[track] = current(track).copy(artist = newArtist)
                    }
                    if (save(changes)) {
                        editor.dismiss()
                        dismiss()
                    }
                }

                fun askArtist(albumTargets: List<Song>) {
                    if (!changeArtist || albumTracks.size <= 1) {
                        finish(albumTargets, listOf(song))
                        return
                    }
                    val options = mutableListOf(
                        context.getString(R.string.family_edit_only_song) to listOf(song)
                    )
                    if (sameArtistTracks.size > 1 && sameArtistTracks.size < albumTracks.size) {
                        options.add(context.getString(R.string.family_edit_same_artist, sameArtistTracks.size) to sameArtistTracks)
                    }
                    options.add(context.getString(R.string.family_edit_all_album, albumTracks.size) to albumTracks)
                    val mixed = sameArtistTracks.size != albumTracks.size
                    val message = context.getString(R.string.family_edit_artist_scope_message, oldAlbum, newArtist) +
                        if (mixed) "\n\n" + context.getString(R.string.family_edit_mixed_warning) else ""
                    var selected = 0
                    val scopeColumn = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(padding, padding, padding, padding)
                    }
                    scopeColumn.addView(TextView(context).apply {
                        text = message
                        textSize = 16f
                    })
                    val choices = RadioGroup(context).apply { orientation = RadioGroup.VERTICAL }
                    options.forEachIndexed { index, option ->
                        val button = RadioButton(context).apply {
                            id = View.generateViewId()
                            text = option.first
                            textSize = 18f
                            minHeight = (56 * density).toInt()
                            setOnClickListener { selected = index }
                        }
                        choices.addView(button)
                        if (index == 0) choices.check(button.id)
                    }
                    scopeColumn.addView(choices)
                    MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.family_edit_artist_scope)
                        .setView(ScrollView(context).apply { addView(scopeColumn) })
                        .setNegativeButton(R.string.lbl_cancel, null)
                        .setPositiveButton(R.string.lbl_save) { _, _ ->
                            finish(albumTargets, options[selected].second)
                        }
                        .show()
                }

                if (changeAlbum && albumTracks.size > 1) {
                    MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.family_edit_album_scope)
                        .setMessage(context.getString(R.string.family_edit_album_scope_message, oldAlbum, newAlbum))
                        .setNegativeButton(R.string.lbl_cancel, null)
                        .setNeutralButton(R.string.family_edit_only_song) { _, _ -> askArtist(listOf(song)) }
                        .setPositiveButton(context.getString(R.string.family_edit_all_album, albumTracks.size)) { _, _ ->
                            askArtist(albumTracks)
                        }
                        .show()
                } else {
                    askArtist(listOf(song))
                }
            }
            editor.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if (save(mapOf(song to LocalMusicEdits(albumOrder = previous.albumOrder)))) {
                    editor.dismiss()
                    dismiss()
                }
            }
        }
        editor.show()
    }

    private fun updateSong(song: Song?) {
        L.d("No song to show, navigating away")
        if (song == null) {
            findNavController().navigateUp()
            return
        }
    }

    private fun updateSongProperties(songProperties: List<SongProperty>) {
        detailAdapter.update(songProperties, UpdateInstructions.Replace(0))
    }
}
