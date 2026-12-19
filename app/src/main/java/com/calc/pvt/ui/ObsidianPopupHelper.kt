package com.calc.pvt.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.calc.pvt.R
import com.calc.pvt.core.UiUtils

/**
 * Lightweight custom Obsidian-Charcoal overflow menu without Material library bloat.
 */
class ObsidianOverflowMenu(
    private val context: Context,
    private val onPaste: () -> Unit,
    private val onOpenNotesVault: () -> Unit,
    private val onToggleGrouping: () -> Unit,
    private val onClearMemory: () -> Unit
) {

    private var popupWindow: PopupWindow? = null

    fun show(anchor: View, indianGroupingEnabled: Boolean) {
        dismiss()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(context, R.drawable.bg_obsidian_card)
            val padV = UiUtils.dpToPx(context, 6f)
            setPadding(0, padV, 0, padV)
            elevation = UiUtils.dpToPxF(context, 8f)
        }

        val groupingLabel = if (indianGroupingEnabled) {
            "Grouping: Indian (10,00,000)"
        } else {
            "Grouping: International (1,000,000)"
        }

        container.addView(createMenuItem(context.getString(R.string.menu_paste)) {
            dismiss()
            onPaste()
        })
        container.addView(createMenuItem(context.getString(R.string.menu_notes_vault)) {
            dismiss()
            onOpenNotesVault()
        })
        container.addView(createMenuItem(groupingLabel) {
            dismiss()
            onToggleGrouping()
        })
        container.addView(createMenuItem(context.getString(R.string.menu_clear_memory)) {
            dismiss()
            onClearMemory()
        })
        container.addView(createDivider())
        container.addView(createInfoItem(context.getString(R.string.menu_about)))

        val widthPx = UiUtils.dpToPx(context, 240f)
        val popup = PopupWindow(
            container,
            widthPx,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            elevation = UiUtils.dpToPxF(context, 10f)
        }

        popupWindow = popup
        val offsetX = -widthPx + anchor.width
        popup.showAsDropDown(anchor, offsetX, UiUtils.dpToPx(context, 4f), Gravity.START)
    }

    fun dismiss() {
        popupWindow?.let {
            if (it.isShowing) {
                it.dismiss()
            }
        }
        popupWindow = null
    }

    private fun createMenuItem(label: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            textSize = 14f
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
            minHeight = UiUtils.dpToPx(context, 44f)
            val padH = UiUtils.dpToPx(context, 16f)
            setPadding(padH, 0, padH, 0)
            val outValue = android.util.TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)) {
                setBackgroundResource(outValue.resourceId)
            }
            setOnClickListener {
                UiUtils.performHaptic(this)
                onClick()
            }
        }
    }

    private fun createInfoItem(label: String): TextView {
        return TextView(context).apply {
            text = label
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
            minHeight = UiUtils.dpToPx(context, 36f)
            val padH = UiUtils.dpToPx(context, 16f)
            setPadding(padH, 0, padH, 0)
        }
    }

    private fun createDivider(): View {
        return View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                UiUtils.dpToPx(context, 1f)
            ).apply {
                val marginH = UiUtils.dpToPx(context, 12f)
                setMargins(marginH, UiUtils.dpToPx(context, 4f), marginH, UiUtils.dpToPx(context, 4f))
            }
            setBackgroundColor(ContextCompat.getColor(context, R.color.neu_stroke_subtle))
        }
    }
}
