package com.calc.pvt.notes

import android.animation.ValueAnimator
import android.app.Dialog
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.drawable.toDrawable
import androidx.core.widget.TextViewCompat
import com.calc.pvt.MainActivity
import com.calc.pvt.R
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.ScreenWakeHelper
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.ActivityNoteEditorBinding
import com.calc.pvt.databinding.DialogObsidianConfirmBinding
import com.calc.pvt.history.HistoryRepository
import com.calc.pvt.ui.NeuDrawable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Obsidian encrypted Note Editor with GZIP + AES-256-GCM auto-save,
 * docked "Insert Calc Result" bar riding cleanly above IME insets,
 * and rounded artifact-free delete confirmation dialog.
 */
class NoteEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityNoteEditorBinding
    private lateinit var prefs: PreferencesStore
    private lateinit var repository: NotesRepository

    private val mainHandler = Handler(Looper.getMainLooper())
    private val decelerateInterpolator = DecelerateInterpolator()
    private val timestampFormatter = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
    private val ioCancelled = AtomicBoolean(false)

    private var noteId: String? = null
    private var lastSavedTitle = ""
    private var lastSavedBody = ""
    private var hasUnsavedChanges = false
    private var isNoteLoaded = false
    private var deletedByUser = false
    private var isStateSaved = false

    private var deleteDialog: Dialog? = null

    private val hideSnackbarRunnable = Runnable {
        val snackbar = binding.tvEditorSnackbar
        if (areSystemAnimationsEnabled()) {
            snackbar.animate()
                .alpha(0f)
                .translationY(UiUtils.dpToPxF(this, 8f))
                .setDuration(140L)
                .withEndAction { snackbar.visibility = View.GONE }
                .start()
        } else {
            snackbar.visibility = View.GONE
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UiUtils.configureObsidianSystemBars(this)
        binding = ActivityNoteEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PreferencesStore.getInstance(this)
        ScreenWakeHelper.apply(this)
        repository = NotesRepository.getInstance(this)
        if (repository.isLockEnabled && !repository.isSessionUnlocked()) {
            finish()
            return
        }
        updateSecureWindowFlag()

        UiUtils.applySystemBarInsets(binding.rootEditorCanvas, includeIme = true)

        noteId = savedInstanceState?.getString(STATE_NOTE_ID)
            ?: intent.getStringExtra(EXTRA_NOTE_ID)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                saveIfModified(showFeedback = false)
                UiUtils.hideImeAndFinish(this@NoteEditorActivity)
            }
        })

        setupTopBar()
        setupInsertCalcDock()
        loadNoteContent(savedInstanceState)
    }

    override fun onStart() {
        super.onStart()
        isStateSaved = false
    }

    override fun onResume() {
        super.onResume()
        isStateSaved = false
        if (repository.isLockEnabled && !repository.isSessionUnlocked()) {
            finish()
            return
        }
        updateSecureWindowFlag()
        ScreenWakeHelper.apply(this)
        refreshLastCalcDock()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        isStateSaved = true
        noteId?.let { outState.putString(STATE_NOTE_ID, it) }
        outState.putString(STATE_DRAFT_TITLE, binding.etNoteTitle.text?.toString().orEmpty())
        outState.putString(STATE_DRAFT_BODY, binding.etNoteBody.text?.toString().orEmpty())
        outState.putBoolean(STATE_DIRTY, hasUnsavedChanges)
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        binding.tvEditorSnackbar.animate().cancel()
        binding.tvEditorSnackbar.visibility = View.GONE
        dismissDeleteDialog()
        if (!deletedByUser) {
            saveIfModified(showFeedback = false)
        }
        super.onPause()
    }

    override fun onDestroy() {
        ioCancelled.set(true)
        dismissDeleteDialog()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun updateSecureWindowFlag() {
        val w = window ?: return
        if (repository.isLockEnabled) {
            w.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun setupTopBar() {
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            binding.tvEditorHeaderTitle,
            14,
            19,
            1,
            TypedValue.COMPLEX_UNIT_SP
        )

        binding.btnBack.setOnClickListener {
            UiUtils.performHaptic(it)
            saveIfModified(showFeedback = false)
            UiUtils.hideImeAndFinish(this)
        }

        binding.btnSaveNote.background = NeuDrawable.createEqualsKey(this, cornerRadiusDp = 12f)
        binding.btnSaveNote.setOnClickListener {
            UiUtils.performConfirmHaptic(it)
            saveIfModified(showFeedback = true, forceSaveEmpty = true)
        }

        binding.btnDeleteNote.setOnClickListener {
            UiUtils.performHaptic(it)
            showDeleteConfirmDialog()
        }
    }

    private fun setupInsertCalcDock() {
        binding.btnInsertCalcResult.background =
            NeuDrawable.createOperatorKey(this, cornerRadiusDp = 12f)

        binding.btnInsertCalcResult.setOnClickListener {
            val calcValue = resolveLatestCalcValue().orEmpty()
            if (calcValue.isEmpty()) {
                refreshLastCalcDock()
                return@setOnClickListener
            }
            UiUtils.performHaptic(it)
            val target = if (binding.etNoteTitle.hasFocus()) {
                binding.etNoteTitle
            } else {
                binding.etNoteBody
            }
            val editable = target.text
            if (editable != null) {
                val start = target.selectionStart.coerceIn(0, editable.length)
                val end = target.selectionEnd.coerceIn(0, editable.length)
                editable.replace(minOf(start, end), maxOf(start, end), calcValue)
            } else {
                target.setText(calcValue)
                target.setSelection(calcValue.length)
            }
            hasUnsavedChanges = true
            showSnackbar("Inserted $calcValue")
        }
    }

    private fun resolveLatestCalcValue(): String? {
        return MainActivity.resolveLatestFormattedResult(
            historyRepository = HistoryRepository.getInstance(this),
            prefs = prefs
        )
    }

    private fun refreshLastCalcDock() {
        val lastCalc = resolveLatestCalcValue()
        if (lastCalc.isNullOrEmpty()) {
            binding.tvLastCalcPreview.text = ""
            binding.dockInsertCalcBar.visibility = View.GONE
        } else {
            binding.dockInsertCalcBar.visibility = View.VISIBLE
            binding.tvLastCalcPreview.text = "Last Calc: $lastCalc"
            binding.btnInsertCalcResult.alpha = 1f
        }
    }

    private fun loadNoteContent(savedInstanceState: Bundle?) {
        val existingId = noteId
        if (savedInstanceState != null) {
            val restoredTitle = savedInstanceState.getString(STATE_DRAFT_TITLE, "")
            val restoredBody = savedInstanceState.getString(STATE_DRAFT_BODY, "")
            binding.etNoteTitle.setText(restoredTitle)
            binding.etNoteBody.setText(restoredBody)
            hasUnsavedChanges = savedInstanceState.getBoolean(STATE_DIRTY, false)
            if (existingId != null) {
                binding.tvEditorHeaderTitle.text = "Edit Note"
                binding.tvLastEdited.text = "Encrypted note"
                repository.findByIdAsync(existingId, ioCancelled) { existingNote ->
                    if (isFinishing || isDestroyed) return@findByIdAsync
                    lastSavedTitle = existingNote?.title ?: ""
                    lastSavedBody = existingNote?.body ?: ""
                    if (existingNote != null) {
                        binding.tvLastEdited.text =
                            "Last edited: ${timestampFormatter.format(Date(existingNote.updatedAt))}"
                    }
                    isNoteLoaded = true
                    attachDirtyWatchers()
                }
            } else {
                lastSavedTitle = ""
                lastSavedBody = ""
                binding.tvEditorHeaderTitle.text = "New Note"
                binding.tvLastEdited.text = "Encrypted note • Draft"
                isNoteLoaded = true
                attachDirtyWatchers()
            }
            return
        }

        if (existingId == null) {
            binding.tvEditorHeaderTitle.text = "New Note"
            binding.tvLastEdited.text = "Encrypted note • Draft"
            isNoteLoaded = true
            attachDirtyWatchers()
            return
        }

        binding.tvEditorHeaderTitle.text = "Edit Note"
        binding.tvLastEdited.text = "Decrypting…"
        binding.etNoteTitle.isEnabled = false
        binding.etNoteBody.isEnabled = false
        repository.findByIdAsync(existingId, ioCancelled) { existingNote ->
            if (isFinishing || isDestroyed) return@findByIdAsync
            binding.etNoteTitle.isEnabled = true
            binding.etNoteBody.isEnabled = true
            if (existingNote != null) {
                binding.etNoteTitle.setText(existingNote.title)
                binding.etNoteBody.setText(existingNote.body)
                lastSavedTitle = existingNote.title
                lastSavedBody = existingNote.body
                hasUnsavedChanges = false
                binding.tvLastEdited.text =
                    "Last edited: ${timestampFormatter.format(Date(existingNote.updatedAt))}"
            } else {
                binding.tvEditorHeaderTitle.text = "New Note"
                binding.tvLastEdited.text = "Encrypted note • Draft"
            }
            isNoteLoaded = true
            attachDirtyWatchers()
        }
    }

    private fun attachDirtyWatchers() {
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                hasUnsavedChanges = true
            }
        }
        binding.etNoteTitle.addTextChangedListener(watcher)
        binding.etNoteBody.addTextChangedListener(watcher)
    }

    private fun saveIfModified(showFeedback: Boolean, forceSaveEmpty: Boolean = false) {
        if (deletedByUser || !isNoteLoaded) return
        val title = binding.etNoteTitle.text?.toString().orEmpty()
        val body = binding.etNoteBody.text?.toString().orEmpty()

        val isBrandNewBlank = noteId == null && title.isBlank() && body.isBlank()
        if (isBrandNewBlank && !forceSaveEmpty) return

        if (!hasUnsavedChanges && title == lastSavedTitle && body == lastSavedBody) {
            if (showFeedback && noteId != null) {
                showSnackbar("Saved")
            }
            return
        }

        val now = System.currentTimeMillis()
        lastSavedTitle = title
        lastSavedBody = body
        hasUnsavedChanges = false

        repository.upsertNoteAsync(noteId, title, body, now) { result ->
            result.onSuccess { saved ->
                noteId = saved.id
                if (!isFinishing && !isDestroyed) {
                    binding.tvEditorHeaderTitle.text = "Edit Note"
                    binding.tvLastEdited.text =
                        "Last edited: ${timestampFormatter.format(Date(saved.updatedAt))}"
                    if (showFeedback) {
                        showSnackbar("Encrypted & saved")
                    }
                }
            }.onFailure {
                if (!isFinishing && !isDestroyed && showFeedback) {
                    showSnackbar("Failed to encrypt note")
                }
            }
        }
    }

    private fun showDeleteConfirmDialog() {
        if (isFinishing || isDestroyed || isStateSaved) return
        dismissDeleteDialog()

        val dialog = Dialog(this, R.style.Theme_Calculator_ObsidianDialog)
        val dlgBinding = DialogObsidianConfirmBinding.inflate(layoutInflater)
        dlgBinding.root.setBackgroundResource(R.drawable.bg_dialog_obsidian)
        dlgBinding.tvDialogTitle.text = "Delete note?"
        dlgBinding.tvDialogMessage.text = "This encrypted note will be permanently deleted."
        dlgBinding.btnDialogConfirm.text = "Delete"
        dialog.setContentView(dlgBinding.root)

        dialog.window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) {
                @Suppress("DEPRECATION")
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
            val rootWidthPx = binding.rootEditorCanvas.width
            val baseWidthPx = if (rootWidthPx > 0) rootWidthPx else resources.displayMetrics.widthPixels
            val widthPx = (baseWidthPx * 0.90f).toInt()
                .coerceAtMost(UiUtils.dpToPx(this@NoteEditorActivity, 400f))
            setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        dlgBinding.btnDialogCancel.setOnClickListener {
            UiUtils.performHaptic(it)
            dismissDeleteDialog()
        }

        dlgBinding.btnDialogConfirm.setOnClickListener {
            UiUtils.performConfirmHaptic(it)
            dismissDeleteDialog()
            deletedByUser = true
            val idToDelete = noteId
            if (idToDelete != null) {
                repository.deleteNoteAsync(idToDelete)
            }
            UiUtils.hideImeAndFinish(this)
        }

        try {
            deleteDialog = dialog
            dialog.show()
        } catch (_: WindowManager.BadTokenException) {
            deleteDialog = null
        } catch (_: IllegalStateException) {
            deleteDialog = null
        }
    }

    private fun dismissDeleteDialog() {
        val dlg = deleteDialog
        deleteDialog = null
        if (dlg != null && dlg.isShowing) {
            try {
                dlg.dismiss()
            } catch (_: IllegalArgumentException) {
                // Already detached
            }
        }
    }

    private fun showSnackbar(message: String) {
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        val snackbar = binding.tvEditorSnackbar
        snackbar.animate().cancel()
        snackbar.text = message
        snackbar.visibility = View.VISIBLE
        if (areSystemAnimationsEnabled()) {
            snackbar.alpha = 0f
            snackbar.translationY = UiUtils.dpToPxF(this, 8f)
            snackbar.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(140L)
                .setInterpolator(decelerateInterpolator)
                .start()
        } else {
            snackbar.alpha = 1f
            snackbar.translationY = 0f
        }
        mainHandler.postDelayed(hideSnackbarRunnable, 1500L)
    }

    private fun areSystemAnimationsEnabled(): Boolean {
        if (!ValueAnimator.areAnimatorsEnabled()) return false
        return try {
            Settings.Global.getFloat(
                contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) > 0f
        } catch (_: SecurityException) {
            true
        }
    }

    companion object {
        const val EXTRA_NOTE_ID = "extra_note_id"

        private const val STATE_NOTE_ID = "state_editor_note_id"
        private const val STATE_DRAFT_TITLE = "state_editor_title"
        private const val STATE_DRAFT_BODY = "state_editor_body"
        private const val STATE_DIRTY = "state_editor_dirty"
    }
}
