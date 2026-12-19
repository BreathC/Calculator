package com.calc.pvt.converter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.calc.pvt.databinding.ItemUnitPickerBinding

/**
 * DiffUtil-powered adapter for the custom dark obsidian unit picker dialog.
 */
class UnitPickerAdapter(
    private val onSelect: (UnitDef) -> Unit
) : ListAdapter<UnitDef, UnitPickerAdapter.UnitViewHolder>(DIFF_CALLBACK) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): UnitViewHolder {
        val binding = ItemUnitPickerBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return UnitViewHolder(binding)
    }

    override fun onBindViewHolder(holder: UnitViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class UnitViewHolder(
        private val binding: ItemUnitPickerBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundUnit: UnitDef? = null

        init {
            binding.root.setOnClickListener {
                boundUnit?.let(onSelect)
            }
        }

        fun bind(unit: UnitDef) {
            boundUnit = unit
            binding.tvPickerSymbol.text = unit.symbol
            binding.tvPickerName.text = unit.name
            binding.tvPickerCode.text = unit.code
        }
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<UnitDef>() {
            override fun areItemsTheSame(oldItem: UnitDef, newItem: UnitDef): Boolean {
                return oldItem.code == newItem.code
            }

            override fun areContentsTheSame(oldItem: UnitDef, newItem: UnitDef): Boolean {
                return oldItem == newItem
            }
        }
    }
}
