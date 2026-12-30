package com.calc.pvt.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.core.widget.ImageViewCompat
import com.calc.pvt.R
import com.calc.pvt.core.UiUtils

/**
 * Custom rounded dark obsidian overflow popup (#151619, zero square corner artifacts)
 * listing Notes, History, Floating Calculator, and Settings with soft crisp (#D8DCE6) vector icons.
 */
class ObsidianOverflowMenu(
    private val context: Context,
    private val onOpenNotes: () -> Unit,
    private val onOpenHistory: () -> Unit,
    private val onOpenFloatingCalc: () -> Unit,
    private val onOpenSettings: () -> Unit
) {

    private var popupWindow: PopupWindow? = null

    fun show(anchor: View) {
        dismiss()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(context, R.drawable.bg_dialog_obsidian)
            val padV = UiUtils.dpToPx(context, 6f)
            setPadding(0, padV, 0, padV)
            elevation = UiUtils.dpToPxF(context, 10f)
            clipToOutline = true
        }

        container.addView(
            createMenuItem(
                iconRes = R.drawable.ic_menu_notes,
                label = context.getString(R.string.menu_notes)
            ) {
                dismiss()
                onOpenNotes()
            }
        )
        container.addView(
            createMenuItem(
                iconRes = R.drawable.ic_history,
                label = context.getString(R.string.menu_history)
            ) {
                dismiss()
                onOpenHistory()
            }
        )
        container.addView(
            createMenuItem(
                iconRes = R.drawable.ic_floating_calc,
                label = context.getString(R.string.menu_floating_calc)
            ) {
                dismiss()
                onOpenFloatingCalc()
            }
        )
        container.addView(
            createMenuItem(
                iconRes = R.drawable.ic_menu_settings,
                label = context.getString(R.string.menu_settings)
            ) {
                dismiss()
                onOpenSettings()
            }
        )

        val widthPx = UiUtils.dpToPx(context, 214f)
        val popup = PopupWindow(
            container,
            widthPx,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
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

    private fun createMenuItem(@DrawableRes iconRes: Int, label: String, onClick: () -> Unit): LinearLayout {
        val padH = UiUtils.dpToPx(context, 16f)
        val iconSize = UiUtils.dpToPx(context, 20f)
        val iconGap = UiUtils.dpToPx(context, 12f)

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = UiUtils.dpToPx(context, 46f)
            setPadding(padH, 0, padH, 0)
            isClickable = true
            isFocusable = true
            val outValue = TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)) {
                setBackgroundResource(outValue.resourceId)
            }
            setOnClickListener {
                UiUtils.performHaptic(this)
                onClick()
            }
        }

        val iconTint = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.overflow_icon_soft))
        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            ImageViewCompat.setImageTintList(this, iconTint)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply {
                marginEnd = iconGap
            }
        }

        val text = TextView(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            includeFontPadding = false
            maxLines = 1
        }

        row.addView(icon)
        row.addView(text)
        return row
    }
}
