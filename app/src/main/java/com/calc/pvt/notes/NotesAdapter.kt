package com.calc.pvt.notes

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.calc.pvt.databinding.ItemNoteCardBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NotesAdapter(
    private val onNoteClick: (NoteItem) -> Unit
) : ListAdapter<NoteItem, NotesAdapter.NoteViewHolder>(DIFF_CALLBACK) {

    private val dateFormatter = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
    private val reusableDate = Date()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): NoteViewHolder {
        val binding = ItemNoteCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return NoteViewHolder(binding)
    }

    override fun onBindViewHolder(holder: NoteViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class NoteViewHolder(
        private val binding: ItemNoteCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundItem: NoteItem? = null

        init {
            binding.root.setOnClickListener {
                boundItem?.let(onNoteClick)
            }
        }

        fun bind(item: NoteItem) {
            boundItem = item
            val titleText = item.title.trim().ifEmpty { "Untitled Note" }
            binding.tvNoteItemTitle.text = titleText

            reusableDate.time = item.updatedAt
            binding.tvNoteItemDate.text = dateFormatter.format(reusableDate)

            val bodyPreview = item.body.trim()
            if (bodyPreview.isEmpty()) {
                binding.tvNoteItemPreview.visibility = View.GONE
            } else {
                binding.tvNoteItemPreview.visibility = View.VISIBLE
                binding.tvNoteItemPreview.text = bodyPreview
            }
        }
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<NoteItem>() {
            override fun areItemsTheSame(oldItem: NoteItem, newItem: NoteItem): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: NoteItem, newItem: NoteItem): Boolean {
                return oldItem == newItem
            }
        }
    }
}
