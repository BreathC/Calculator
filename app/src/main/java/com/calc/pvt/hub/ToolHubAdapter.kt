package com.calc.pvt.hub

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.calc.pvt.R
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.ItemToolCardBinding
import com.calc.pvt.ui.NeuDrawable

/**
 * DiffUtil-powered grid adapter rendering calm #BCC3D0 icons on #151619 [NeuDrawable] cards
 * with responsive icon sizing (20dp / 22dp / 24dp).
 */
class ToolHubAdapter(
    private val animationsEnabled: () -> Boolean,
    private val onToolClick: (ToolItem) -> Unit
) : ListAdapter<ToolItem, ToolHubAdapter.ToolViewHolder>(DIFF_CALLBACK) {

    private val decelerateInterpolator = DecelerateInterpolator()
    private var iconSizePx: Int = 0
    private var softIconTint: ColorStateList? = null

    fun setIconSizePx(sizePx: Int) {
        if (sizePx > 0 && sizePx != iconSizePx) {
            iconSizePx = sizePx
            if (itemCount > 0) {
                notifyItemRangeChanged(0, itemCount)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ToolViewHolder {
        val ctx = parent.context
        if (iconSizePx <= 0) {
            iconSizePx = UiUtils.dpToPx(ctx, 22f)
        }
        val tint = softIconTint ?: ColorStateList.valueOf(
            ContextCompat.getColor(ctx, R.color.hub_icon_soft)
        ).also { softIconTint = it }

        val binding = ItemToolCardBinding.inflate(
            LayoutInflater.from(ctx),
            parent,
            false
        )
        binding.root.background = NeuDrawable.createCardSurface(ctx, cornerRadiusDp = 16f)
        ImageViewCompat.setImageTintList(binding.ivToolIcon, tint)
        return ToolViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ToolViewHolder, position: Int) {
        holder.bind(getItem(position), iconSizePx)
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

        fun bind(item: ToolItem, targetIconPx: Int) {
            boundItem = item
            if (targetIconPx > 0) {
                val lp = binding.ivToolIcon.layoutParams
                if (lp.width != targetIconPx || lp.height != targetIconPx) {
                    lp.width = targetIconPx
                    lp.height = targetIconPx
                    binding.ivToolIcon.layoutParams = lp
                }
            }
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
