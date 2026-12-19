package com.calc.pvt.hub

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.ItemToolCardBinding
import com.calc.pvt.ui.NeuDrawable

/**
 * DiffUtil-powered grid adapter rendering crisp #F5F6FA icons on #151619 [NeuDrawable] cards.
 */
class ToolHubAdapter(
    private val animationsEnabled: () -> Boolean,
    private val onToolClick: (ToolItem) -> Unit
) : ListAdapter<ToolItem, ToolHubAdapter.ToolViewHolder>(DIFF_CALLBACK) {

    private val decelerateInterpolator = DecelerateInterpolator()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ToolViewHolder {
        val binding = ItemToolCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        binding.root.background = NeuDrawable.createCardSurface(parent.context, cornerRadiusDp = 16f)
        return ToolViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ToolViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    @SuppressLint("ClickableViewAccessibility")
    inner class ToolViewHolder(
        private val binding: ItemToolCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundItem: ToolItem? = null

        init {
            binding.root.setOnClickListener {
                boundItem?.let(onToolClick)
            }
            binding.root.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        UiUtils.performHaptic(v)
                        v.animate().cancel()
                        if (animationsEnabled()) {
                            v.scaleX = 0.96f
                            v.scaleY = 0.96f
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.animate().cancel()
                        if (animationsEnabled()) {
                            v.animate()
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(90L)
                                .setInterpolator(decelerateInterpolator)
                                .start()
                        } else {
                            v.scaleX = 1f
                            v.scaleY = 1f
                        }
                    }
                }
                false
            }
        }

        fun bind(item: ToolItem) {
            boundItem = item
            binding.ivToolIcon.setImageResource(item.iconRes)
            binding.tvToolTitle.text = item.title
            binding.tvToolSubtitle.text = item.subtitle
        }
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<ToolItem>() {
            override fun areItemsTheSame(oldItem: ToolItem, newItem: ToolItem): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: ToolItem, newItem: ToolItem): Boolean {
                return oldItem == newItem
            }
        }
    }
}
