package com.calc.pvt.history

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.calc.pvt.R
import com.calc.pvt.databinding.ItemHistoryEntryBinding
import com.calc.pvt.engine.NumberFormatter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * DiffUtil-powered RecyclerView adapter for calculation history entries.
 */
class HistoryAdapter(
    private var indianGrouping: Boolean,
    private val onItemClick: (HistoryEntry) -> Unit
) : ListAdapter<HistoryEntry, HistoryAdapter.HistoryViewHolder>(DIFF_CALLBACK) {

    private val dateFormat = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
    private val reusableDate = Date()

    fun setIndianGrouping(enabled: Boolean) {
        if (indianGrouping != enabled) {
            indianGrouping = enabled
            submitList(currentList.toList())
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryViewHolder {
        val binding = ItemHistoryEntryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return HistoryViewHolder(binding)
    }

    override fun onBindViewHolder(holder: HistoryViewHolder, position: Int) {
        val entry = getItem(position)
        reusableDate.time = entry.timestamp
        val formattedTime = dateFormat.format(reusableDate)
        val formattedExpr = NumberFormatter.formatExpressionNumbers(entry.expression, indianGrouping)
        holder.bind(entry, formattedExpr, formattedTime)
    }

    inner class HistoryViewHolder(
        private val binding: ItemHistoryEntryBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundEntry: HistoryEntry? = null

        init {
            binding.root.setOnClickListener {
                boundEntry?.let(onItemClick)
            }
        }

        fun bind(entry: HistoryEntry, formattedExpression: String, formattedTime: String) {
            boundEntry = entry
            binding.root.setBackgroundResource(
                if (entry.isPinned) R.drawable.bg_obsidian_card_pinned else R.drawable.bg_obsidian_card
            )
            binding.ivPinBadge.visibility = if (entry.isPinned) View.VISIBLE else View.GONE
            binding.tvHistoryTimestamp.text = formattedTime
            binding.tvHistoryExpression.text = formattedExpression
            binding.tvHistoryResult.text = entry.formattedResult
        }
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<HistoryEntry>() {
            override fun areItemsTheSame(oldItem: HistoryEntry, newItem: HistoryEntry): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: HistoryEntry, newItem: HistoryEntry): Boolean {
                return oldItem == newItem
            }
        }
    }
}
