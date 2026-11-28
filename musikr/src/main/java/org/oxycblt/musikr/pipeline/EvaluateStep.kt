/*
 * Copyright (c) 2024 Auxio Project
 * EvaluateStep.kt is part of Auxio.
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
 
package org.oxycblt.musikr.pipeline

import android.content.Context
import android.util.Log
import kotlinx.coroutines.channels.Channel
import org.oxycblt.musikr.BuildConfig
import org.oxycblt.musikr.Config
import org.oxycblt.musikr.Interpretation
import org.oxycblt.musikr.LocalMusicEdits
import org.oxycblt.musikr.MutableLibrary
import org.oxycblt.musikr.graph.MusicGraph
import org.oxycblt.musikr.model.LibraryFactory
import org.oxycblt.musikr.playlist.db.StoredPlaylists
import org.oxycblt.musikr.playlist.interpret.PlaylistInterpreter
import org.oxycblt.musikr.tag.interpret.TagInterpreter

internal interface EvaluateStep {
    suspend fun evaluate(extractedMusic: Channel<Extracted>): MutableLibrary

    companion object {
        fun new(context: Context, config: Config, interpretation: Interpretation): EvaluateStep =
            EvaluateStepImpl(
                context,
                TagInterpreter.new(interpretation),
                PlaylistInterpreter.new(interpretation),
                config.storage.storedPlaylists,
                LibraryFactory.new(),
                config.acceptSong,
            )
    }
}

private class EvaluateStepImpl(
    private val context: Context,
    private val tagInterpreter: TagInterpreter,
    private val playlistInterpreter: PlaylistInterpreter,
    private val storedPlaylists: StoredPlaylists,
    private val libraryFactory: LibraryFactory,
    private val acceptSong: (org.oxycblt.musikr.PendingMusic) -> Boolean,
) : EvaluateStep {
    override suspend fun evaluate(extractedMusic: Channel<Extracted>): MutableLibrary {
        val builder = MusicGraph.builder()
        for (extracted in extractedMusic) {
            when (extracted) {
                is RawSong -> {
                    val original = tagInterpreter.interpret(extracted)
                    val pending = org.oxycblt.musikr.PendingMusic(
                        original.uri, original.v363Uid, original.path.name ?: original.rawName,
                        original.rawName, original.preAlbum.rawName.orEmpty(),
                        original.preArtists.mapNotNull { it.rawName }.joinToString(" / "),
                        original.durationMs,
                    )
                    if (!acceptSong(pending)) continue
                    val edits = LocalMusicEdits.read(context, extracted.file.uri, original.v363Uid)
                    if (edits == LocalMusicEdits()) {
                        builder.add(original)
                    } else {
                        val tags = extracted.tags
                        val editedTags = tags.copy(
                            name = edits.title ?: tags.name,
                            sortName = if (edits.title != null) null else tags.sortName,
                            albumName = edits.album ?: tags.albumName,
                            albumSortName = if (edits.album != null) null else tags.albumSortName,
                            albumMusicBrainzId = if (edits.album != null) null else tags.albumMusicBrainzId,
                            artistNames = edits.artist?.let { listOf(it) } ?: tags.artistNames,
                            artistSortNames = if (edits.artist != null) emptyList() else tags.artistSortNames,
                            artistMusicBrainzIds = if (edits.artist != null) emptyList() else tags.artistMusicBrainzIds,
                        )
                        val updated = tagInterpreter.interpret(extracted.copy(tags = editedTags))
                        // Preserve all compatibility identifiers for playlists and playback restoration.
                        builder.add(updated.copy(
                            v363Uid = original.v363Uid,
                            v400Uid = original.v400Uid,
                            v401Uid = original.v401Uid,
                            localAlbumOrder = edits.albumOrder,
                        ))
                    }
                }
                is RawPlaylist -> builder.add(playlistInterpreter.interpret(extracted.file))
                is NotAudio -> {}
                is InvalidSong -> {}
            }
        }
        val graph = builder.build()

        // Render graph to Graphviz in debug mode
        if (BuildConfig.DEBUG) {
            try {
                val fileName = "music_graph_debug.dot"
                graph.renderToGraphviz(context, fileName)
                val filePath = context.filesDir.resolve(fileName).absolutePath
                Log.d("EvaluateStep", "Music graph rendered to: $filePath")
                Log.d("EvaluateStep", "To pull the file, run: adb pull $filePath")
            } catch (e: Exception) {
                Log.e("EvaluateStep", "Failed to render music graph", e)
            }
        }

        return libraryFactory.create(graph, storedPlaylists, playlistInterpreter)
    }
}
