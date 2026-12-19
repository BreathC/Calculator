package com.calc.pvt.history

import android.app.Dialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.calc.pvt.R
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.ActivityHistoryBinding
import com.calc.pvt.databinding.DialogObsidianConfirmBinding
import com.calc.pvt.ui.NeuDrawable
import kotlin.math.abs

/**
 * Interactive Calculation History Activity with live search, DiffUtil list,
 * swipe-to-delete with 4-second Undo banner, and pinned Quick-Operator Dock.
 */
class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryBinding
    private lateinit var repository: HistoryRepository
    private lateinit var prefs: PreferencesStore
    private lateinit var historyAdapter: HistoryAdapter

    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentQuery: String = ""
    private var selectedOperator: String? = null
    private var pendingUndoRecord: HistoryRepository.DeletedRecord? = null
    private var confirmDialog: Dialog? = null

    private lateinit var dockInactiveDrawable: NeuDrawable
    private lateinit var dockActiveDrawable: NeuDrawable

    private val hideUndoRunnable = Runnable {
        pendingUndoRecord = null
        binding.undoBanner.visibility = View.GONE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UiUtils.configureObsidianSystemBars(this)
        binding = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = HistoryRepository.getInstance(this)
        prefs = PreferencesStore.getInstance(this)

        UiUtils.applySystemBarInsets(binding.rootHistoryCanvas, includeIme = true)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                UiUtils.hideImeAndFinish(this@HistoryActivity)
            }
        })

        if (savedInstanceState != null) {
            currentQuery = savedInstanceState.getString(STATE_QUERY, "")
            selectedOperator = savedInstanceState.getString(STATE_SELECTED_OP)
        }

        setupTopBar()
        setupSearchBar()
        setupRecyclerView()
        setupUndoBanner()
        setupQuickOperatorDock()

        refreshHistoryList()
    }

    override fun onResume() {
        super.onResume()
        UiUtils.applyKeepScreenOn(this, prefs.keepScreenOn)
        historyAdapter.setIndianGrouping(prefs.indianGrouping)
        refreshHistoryList()
    }

    override fun onPause() {
        dismissConfirmDialogSafely()
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        dismissConfirmDialogSafely()
        if (::binding.isInitialized) {
            binding.rvHistory.adapter = null
        }
        super.onDestroy()
    }

    private fun dismissConfirmDialogSafely() {
        val dlg = confirmDialog
        confirmDialog = null
        if (dlg != null && dlg.isShowing) {
            try {
                dlg.dismiss()
            } catch (_: IllegalArgumentException) {
                // Window already detached
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_QUERY, currentQuery)
        outState.putString(STATE_SELECTED_OP, selectedOperator)
    }

    private fun setupTopBar() {
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            binding.tvHistoryTitle,
            14,
            18,
            1,
            TypedValue.COMPLEX_UNIT_SP
        )

        binding.btnBack.setOnClickListener {
            UiUtils.performHaptic(it)
            UiUtils.hideImeAndFinish(this)
        }

        binding.btnClearAll.setOnClickListener {
            UiUtils.performHaptic(it)
            if (repository.size() == 0) return@setOnClickListener
            showClearConfirmationDialog()
        }
    }

    private fun setupSearchBar() {
        if (currentQuery.isNotEmpty()) {
            binding.etSearch.setText(currentQuery)
            binding.etSearch.setSelection(currentQuery.length)
            binding.btnClearSearch.visibility = View.VISIBLE
        }

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                currentQuery = s?.toString() ?: ""
                binding.btnClearSearch.visibility = if (currentQuery.isNotEmpty()) View.VISIBLE else View.GONE
                refreshHistoryList()
            }
        })

        binding.btnClearSearch.setOnClickListener {
            UiUtils.performHaptic(it)
            binding.etSearch.setText("")
        }
    }

    private fun setupRecyclerView() {
        historyAdapter = HistoryAdapter(prefs.indianGrouping) { entry ->
            UiUtils.performHaptic(binding.rvHistory)
            returnSelectedEntry(entry)
        }

        binding.rvHistory.apply {
            layoutManager = LinearLayoutManager(this@HistoryActivity)
            adapter = historyAdapter
            setHasFixedSize(true)
        }

        val swipeCallback = SwipeToDeleteCallback()
        ItemTouchHelper(swipeCallback).attachToRecyclerView(binding.rvHistory)
    }

    private fun setupUndoBanner() {
        binding.btnUndo.setOnClickListener {
            UiUtils.performHaptic(it)
            val record = pendingUndoRecord ?: return@setOnClickListener
            pendingUndoRecord = null
            mainHandler.removeCallbacks(hideUndoRunnable)
            binding.undoBanner.visibility = View.GONE
            repository.restore(record.entry, record.originalIndex)
            refreshHistoryList()
            if (currentQuery.isBlank() && record.originalIndex == 0) {
                binding.rvHistory.scrollToPosition(0)
            }
        }
    }

    private fun setupQuickOperatorDock() {
        dockInactiveDrawable = NeuDrawable.createFunctionKey(this, cornerRadiusDp = 14f)
        dockActiveDrawable = NeuDrawable.createOperatorKey(this, cornerRadiusDp = 14f)

        val dockMap = mapOf(
            binding.btnDockAdd to "+",
            binding.btnDockSub to "−",
            binding.btnDockMul to "×",
            binding.btnDockDiv to "÷"
        )

        dockMap.forEach { (view, op) ->
            view.setOnClickListener {
                UiUtils.performHaptic(view)
                selectedOperator = if (selectedOperator == op) null else op
                updateQuickOperatorDockUi()
            }
        }

        updateQuickOperatorDockUi()
    }

    private fun updateQuickOperatorDockUi() {
        updateDockButton(binding.btnDockAdd, "+")
        updateDockButton(binding.btnDockSub, "−")
        updateDockButton(binding.btnDockMul, "×")
        updateDockButton(binding.btnDockDiv, "÷")

        val op = selectedOperator
        binding.tvDockHint.text = if (op == null) {
            getString(R.string.history_dock_hint)
        } else {
            getString(R.string.history_dock_hint_op, op)
        }
    }

    private fun updateDockButton(button: AppCompatTextView, op: String) {
        val active = selectedOperator == op
        button.background = if (active) dockActiveDrawable else dockInactiveDrawable
    }

    private fun refreshHistoryList() {
        val filtered = repository.search(currentQuery)
        historyAdapter.submitList(filtered)

        val isEmpty = filtered.isEmpty()
        binding.emptyStateLayout.visibility = if (isEmpty) View.VISIBLE else View.GONE
        binding.rvHistory.visibility = if (isEmpty) View.GONE else View.VISIBLE

        if (isEmpty) {
            if (currentQuery.isNotBlank()) {
                binding.tvEmptyTitle.setText(R.string.history_no_matches)
                binding.tvEmptySubtitle.visibility = View.GONE
            } else {
                binding.tvEmptyTitle.setText(R.string.history_empty_title)
                binding.tvEmptySubtitle.visibility = View.VISIBLE
            }
        }

        val hasAnyEntries = repository.size() > 0
        binding.btnClearAll.isEnabled = hasAnyEntries
        binding.btnClearAll.alpha = if (hasAnyEntries) 1f else 0.35f
    }

    private fun showUndoBanner(deleted: HistoryRepository.DeletedRecord) {
        pendingUndoRecord = deleted
        mainHandler.removeCallbacks(hideUndoRunnable)
        binding.undoBanner.visibility = View.VISIBLE
        mainHandler.postDelayed(hideUndoRunnable, UNDO_TIMEOUT_MS)
    }

    private fun showClearConfirmationDialog() {
        if (isFinishing || isDestroyed) return
        confirmDialog?.dismiss()
        val dialog = Dialog(this, R.style.Theme_Calculator_ObsidianDialog)
        val dialogBinding = DialogObsidianConfirmBinding.inflate(layoutInflater)
        dialogBinding.root.setBackgroundResource(R.drawable.bg_dialog_obsidian)
        dialog.setContentView(dialogBinding.root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val baseW = binding.rootHistoryCanvas.width.takeIf { it > 0 }
                ?: resources.displayMetrics.widthPixels
            val widthPx = (baseW * 0.90f).toInt()
                .coerceAtMost(UiUtils.dpToPx(this@HistoryActivity, 400f))
            setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        dialogBinding.btnDialogCancel.setOnClickListener {
            UiUtils.performHaptic(it)
            dialog.dismiss()
        }
        dialogBinding.btnDialogConfirm.setOnClickListener {
            UiUtils.performConfirmHaptic(it)
            dialog.dismiss()
            pendingUndoRecord = null
            mainHandler.removeCallbacks(hideUndoRunnable)
            binding.undoBanner.visibility = View.GONE
            repository.clearAll()
            refreshHistoryList()
        }

        try {
            confirmDialog = dialog
            dialog.show()
        } catch (_: WindowManager.BadTokenException) {
            confirmDialog = null
        } catch (_: IllegalStateException) {
            confirmDialog = null
        }
    }

    private fun returnSelectedEntry(entry: HistoryEntry) {
        val resultIntent = Intent().apply {
            putExtra(EXTRA_SELECTED_RESULT, entry.rawResult)
            selectedOperator?.let { putExtra(EXTRA_SELECTED_OPERATOR, it) }
        }
        setResult(RESULT_OK, resultIntent)
        UiUtils.hideImeAndFinish(this)
    }

    /**
     * Swipe-to-delete callback with pre-allocated Paint, RectF, Path, and Drawable
     * so ZERO objects are allocated during [onChildDraw].
     */
    private inner class SwipeToDeleteCallback : ItemTouchHelper.SimpleCallback(
        0,
        ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
    ) {
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(this@HistoryActivity, R.color.danger_crimson)
        }
        private val bgRect = RectF()
        private val clipPath = Path()
        private val cornerRadiusPx = UiUtils.dpToPxF(this@HistoryActivity, 16f)
        private val iconMarginPx = UiUtils.dpToPx(this@HistoryActivity, 20f)
        private val iconSizePx = UiUtils.dpToPx(this@HistoryActivity, 24f)
        private val trashDrawable = ContextCompat.getDrawable(
            this@HistoryActivity,
            R.drawable.ic_delete_sweep
        )?.mutate()?.apply {
            setTint(ContextCompat.getColor(this@HistoryActivity, R.color.text_primary))
        }

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder
        ): Boolean = false

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
            val pos = viewHolder.bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION) return
            val entry = historyAdapter.currentList.getOrNull(pos) ?: return
            UiUtils.performHaptic(binding.rvHistory)
            val deleted = repository.deleteById(entry.id) ?: return
            refreshHistoryList()
            showUndoBanner(deleted)
        }

        override fun onChildDraw(
            c: Canvas,
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            dX: Float,
            dY: Float,
            actionState: Int,
            isCurrentlyActive: Boolean
        ) {
            val itemView = viewHolder.itemView
            if (abs(dX) > 1f) {
                if (dX > 0f) {
                    bgRect.set(
                        itemView.left.toFloat(),
                        itemView.top.toFloat(),
                        itemView.left + dX,
                        itemView.bottom.toFloat()
                    )
                } else {
                    bgRect.set(
                        itemView.right + dX,
                        itemView.top.toFloat(),
                        itemView.right.toFloat(),
                        itemView.bottom.toFloat()
                    )
                }

                clipPath.reset()
                clipPath.addRoundRect(
                    itemView.left.toFloat(),
                    itemView.top.toFloat(),
                    itemView.right.toFloat(),
                    itemView.bottom.toFloat(),
                    cornerRadiusPx,
                    cornerRadiusPx,
                    Path.Direction.CW
                )

                val saveCount = c.save()
                c.clipPath(clipPath)
                c.drawRect(bgRect, bgPaint)

                trashDrawable?.let { icon ->
                    val iconTop = itemView.top + (itemView.height - iconSizePx) / 2
                    val iconBottom = iconTop + iconSizePx
                    if (dX > 0f) {
                        val iconLeft = itemView.left + iconMarginPx
                        val iconRight = iconLeft + iconSizePx
                        if (dX > iconMarginPx) {
                            icon.setBounds(iconLeft, iconTop, iconRight, iconBottom)
                            icon.draw(c)
                        }
                    } else {
                        val iconRight = itemView.right - iconMarginPx
                        val iconLeft = iconRight - iconSizePx
                        if (-dX > iconMarginPx) {
                            icon.setBounds(iconLeft, iconTop, iconRight, iconBottom)
                            icon.draw(c)
                        }
                    }
                }
                c.restoreToCount(saveCount)
            }

            super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
        }
    }

    companion object {
        const val EXTRA_SELECTED_RESULT = "extra_selected_result"
        const val EXTRA_SELECTED_OPERATOR = "extra_selected_operator"

        private const val UNDO_TIMEOUT_MS = 4000L
        private const val STATE_QUERY = "state_history_query"
        private const val STATE_SELECTED_OP = "state_selected_op"
    }
}
