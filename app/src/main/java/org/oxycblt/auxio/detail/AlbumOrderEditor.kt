package org.oxycblt.auxio.detail

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.oxycblt.auxio.R
import org.oxycblt.auxio.list.sort.Sort
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.LocalMusicEdits
import org.oxycblt.musikr.Song

/** Reorder a draft; the original metadata and the playlist IDs stay untouched. */
fun showAlbumOrderEditor(context: Context, album: Album, sort: Sort, onSaved: () -> Unit) {
    val songs = sort.albumSongs(album).toMutableList()
    if (songs.isEmpty()) return
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (density * value).toInt()
    val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(8))
    }
    val instructions = TextView(context).apply {
        text = context.getString(R.string.family_order_instructions)
        textSize = 16f
    }
    column.addView(instructions)
    val search = Button(context).apply {
        setText(R.string.family_order_find_official)
        setOnClickListener {
            val query = album.artists.resolveNames(context) + " " + album.name.resolve(context) +
                " " + context.getString(R.string.family_order_search_terms)
            val uri = Uri.parse("https://www.google.com/search").buildUpon()
                .appendQueryParameter("q", query).build()
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(context, R.string.family_order_no_browser, Toast.LENGTH_SHORT).show()
            }
        }
    }
    column.addView(search)
    val list = RecyclerView(context).apply {
        layoutManager = LinearLayoutManager(context)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(360)
        )
    }
    column.addView(list)
    var resetToOriginal = false
    class Row(val row: LinearLayout, val label: TextView, val up: Button, val down: Button) :
        RecyclerView.ViewHolder(row)

    val adapter = object : RecyclerView.Adapter<Row>() {
        override fun getItemCount() = songs.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Row {
            val row = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                minimumHeight = dp(64)
            }
            val label = TextView(parent.context).apply {
                textSize = 18f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setPadding(0, dp(8), dp(4), dp(8))
            }
            row.addView(label)
            fun arrow(symbol: String, description: Int) = Button(parent.context).apply {
                text = symbol
                contentDescription = context.getString(description)
                layoutParams = LinearLayout.LayoutParams(dp(52), dp(56))
                minWidth = 0
                minimumWidth = 0
                setPadding(0, 0, 0, 0)
                row.addView(this)
            }
            return Row(row, label, arrow("↑", R.string.family_order_up), arrow("↓", R.string.family_order_down))
        }

        fun move(from: Int, to: Int): Boolean {
            if (from !in songs.indices || to !in songs.indices || from == to) return false
            songs.add(to, songs.removeAt(from))
            resetToOriginal = false
            notifyItemMoved(from, to)
            notifyItemRangeChanged(minOf(from, to), kotlin.math.abs(from - to) + 1)
            return true
        }

        override fun onBindViewHolder(holder: Row, position: Int) {
            holder.label.text = "${position + 1}. ${songs[position].name.resolve(context)}"
            holder.up.isEnabled = position > 0
            holder.down.isEnabled = position < songs.lastIndex
            holder.up.setOnClickListener {
                val index = holder.bindingAdapterPosition
                if (index != RecyclerView.NO_POSITION) move(index, index - 1)
            }
            holder.down.setOnClickListener {
                val index = holder.bindingAdapterPosition
                if (index != RecyclerView.NO_POSITION) move(index, index + 1)
            }
        }
    }
    list.adapter = adapter
    ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
        override fun onMove(rv: RecyclerView, source: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) =
            adapter.move(source.bindingAdapterPosition, target.bindingAdapterPosition)
        override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit
        override fun isLongPressDragEnabled() = true
    }).attachToRecyclerView(list)

    val dialog = MaterialAlertDialogBuilder(context)
        .setTitle(R.string.family_order_edit)
        .setView(column)
        .setNegativeButton(R.string.lbl_cancel, null)
        .setNeutralButton(R.string.family_order_reset, null)
        .setPositiveButton(R.string.lbl_save, null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            songs.clear()
            songs.addAll(sort.songs(album.songs))
            resetToOriginal = true
            adapter.notifyDataSetChanged()
            list.scrollToPosition(0)
            Toast.makeText(context, R.string.family_order_reset_preview, Toast.LENGTH_SHORT).show()
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val edits = songs.mapIndexed { index, song ->
                val old = LocalMusicEdits.read(context, song.uri, song.uid)
                (song.uri to song.uid) to old.copy(albumOrder = if (resetToOriginal) null else index + 1)
            }.toMap()
            if (LocalMusicEdits.saveAll(context, edits)) {
                onSaved()
                Toast.makeText(context, R.string.family_order_saved, Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            } else {
                Toast.makeText(context, R.string.family_edit_failed, Toast.LENGTH_LONG).show()
            }
        }
    }
    dialog.show()
}
