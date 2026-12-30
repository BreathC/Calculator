package com.calc.pvt.notes

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Intent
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
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.calc.pvt.R
import com.calc.pvt.core.HapticEngine
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.ScreenWakeHelper
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.ActivityNotesBinding
import com.calc.pvt.databinding.DialogVaultLockConfigBinding
import com.calc.pvt.databinding.DialogVaultPinUnlockBinding
import com.calc.pvt.ui.NeuDrawable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Encrypted Notes Vault Activity protected by AES-256-GCM + GZIP + PBKDF2 PIN
 * and strictly user-controlled BiometricPrompt unlock.
 */
class NotesActivity : AppCompatActivity() {

    private lateinit var binding: ActivityNotesBinding
    private lateinit var prefs: PreferencesStore
    private lateinit var repository: NotesRepository
    private lateinit var adapter: NotesAdapter

    private val mainHandler = Handler(Looper.getMainLooper())
    private val decelerateInterpolator = DecelerateInterpolator()
    private val ioCancelled = AtomicBoolean(false)

    private var activeDialog: Dialog? = null
    private var activeBiometricPrompt: BiometricPrompt? = null

    private var isUnlocked = false
    private var isStateSaved = false
    private var currentQuery = ""
    private var notesLoadedOnce = false

    private val hideSnackbarRunnable = Runnable {
        val snackbar = binding.tvNotesSnackbar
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
        binding = ActivityNotesBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PreferencesStore.getInstance(this)
        ScreenWakeHelper.apply(this)
        repository = NotesRepository.getInstance(this)
        updateSecureWindowFlag()

        if (savedInstanceState != null) {
            isUnlocked = savedInstanceState.getBoolean(STATE_UNLOCKED, false) && repository.isSessionUnlocked()
            currentQuery = savedInstanceState.getString(STATE_QUERY, "")
        }

        UiUtils.applySystemBarInsets(binding.rootNotesCanvas, includeIme = true)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                UiUtils.hideImeAndFinish(this@NotesActivity)
            }
        })

        setupTopBar()
        setupSearchBar()
        setupRecyclerView()
        setupLockedControls()

        if (!repository.isLockEnabled) {
            isUnlocked = true
            repository.setSessionUnlocked(true)
        }
        renderVaultVisibility()
    }

    override fun onStart() {
        super.onStart()
        isStateSaved = false
    }

    override fun onResume() {
        super.onResume()
        isStateSaved = false
        ScreenWakeHelper.apply(this)
        updateSecureWindowFlag()
        updateLockIcon()

        if (!repository.isLockEnabled) {
            isUnlocked = true
            repository.setSessionUnlocked(true)
            renderVaultVisibility()
            loadAndRenderNotes()
        } else if (isUnlocked) {
            repository.setSessionUnlocked(true)
            renderVaultVisibility()
            loadAndRenderNotes()
        } else {
            renderVaultVisibility()
            triggerUnlockFlow()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        isStateSaved = true
        outState.putBoolean(STATE_UNLOCKED, isUnlocked)
        outState.putString(STATE_QUERY, currentQuery)
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        binding.tvNotesSnackbar.animate().cancel()
        binding.tvNotesSnackbar.visibility = View.GONE
        dismissActiveDialog()
        cancelActiveBiometricPrompt()
        super.onPause()
    }

    override fun onDestroy() {
        ioCancelled.set(true)
        dismissActiveDialog()
        cancelActiveBiometricPrompt()
        mainHandler.removeCallbacksAndMessages(null)
        if (::binding.isInitialized) {
            binding.rvNotes.adapter = null
        }
        super.onDestroy()
    }

    private fun setupTopBar() {
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            binding.tvNotesTitle,
            14,
            19,
            1,
            TypedValue.COMPLEX_UNIT_SP
        )

        binding.btnBack.setOnClickListener {
            UiUtils.performHaptic(it)
            UiUtils.hideImeAndFinish(this)
        }

        binding.btnNewNote.background = NeuDrawable.createEqualsKey(this, cornerRadiusDp = 12f)
        binding.btnNewNote.setOnClickListener {
            if (!isUnlocked && repository.isLockEnabled) {
                triggerUnlockFlow()
                return@setOnClickListener
            }
            UiUtils.performHaptic(it)
            openNoteEditor(noteId = null)
        }

        binding.btnVaultLockSettings.setOnClickListener {
            UiUtils.performHaptic(it)
            if (repository.isLockEnabled && !isUnlocked) {
                triggerUnlockFlow()
            } else {
                showConfigureLockDialog()
            }
        }
    }

    private fun setupSearchBar() {
        if (currentQuery.isNotEmpty()) {
            binding.etSearchNotes.setText(currentQuery)
            binding.btnClearNoteSearch.visibility = View.VISIBLE
        }

        binding.etSearchNotes.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString().orEmpty()
                currentQuery = query
                binding.btnClearNoteSearch.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                if (isUnlocked && notesLoadedOnce) {
                    applySearchFilter()
                }
            }
        })

        binding.btnClearNoteSearch.setOnClickListener {
            UiUtils.performHaptic(it)
            binding.etSearchNotes.setText("")
        }
    }

    private fun setupRecyclerView() {
        adapter = NotesAdapter { note ->
            UiUtils.performHaptic(binding.rvNotes)
            openNoteEditor(note.id)
        }
        binding.rvNotes.layoutManager = LinearLayoutManager(this)
        binding.rvNotes.setHasFixedSize(true)
        binding.rvNotes.adapter = adapter
    }

    private fun setupLockedControls() {
        binding.btnUnlockWithPin.background = NeuDrawable.createEqualsKey(this, cornerRadiusDp = 14f)
        binding.btnUnlockWithBiometric.background = NeuDrawable.createFunctionKey(this, cornerRadiusDp = 14f)

        binding.btnUnlockWithPin.setOnClickListener {
            UiUtils.performHaptic(it)
            showPinUnlockDialog()
        }

        binding.btnUnlockWithBiometric.setOnClickListener {
            UiUtils.performHaptic(it)
            // Strictly enforce Biometric ON/OFF toggle
            if (repository.isLockEnabled && repository.isBiometricEnabled && isBiometricAvailable()) {
                launchBiometricPrompt()
            } else {
                showPinUnlockDialog()
            }
        }
    }

    private fun updateLockIcon() {
        val iconRes = if (repository.isLockEnabled) {
            R.drawable.ic_vault_lock
        } else {
            R.drawable.ic_vault_unlock
        }
        binding.btnVaultLockSettings.setImageResource(iconRes)
    }

    private fun renderVaultVisibility() {
        val unlockedOrOpen = isUnlocked || !repository.isLockEnabled
        if (unlockedOrOpen) {
            binding.vaultLockedContainer.visibility = View.GONE
            binding.vaultUnlockedContainer.visibility = View.VISIBLE
            binding.btnNewNote.visibility = View.VISIBLE
        } else {
            binding.vaultUnlockedContainer.visibility = View.GONE
            binding.vaultLockedContainer.visibility = View.VISIBLE
            binding.btnNewNote.visibility = View.GONE
            val showBioButton = repository.isBiometricEnabled && isBiometricAvailable()
            binding.btnUnlockWithBiometric.visibility = if (showBioButton) View.VISIBLE else View.GONE
        }
    }

    private fun triggerUnlockFlow() {
        if (!canShowWindowUi()) return
        if (activeDialog?.isShowing == true) return

        // Strictly respect Biometric Unlock ON/OFF setting: NEVER launch BiometricPrompt when OFF
        if (repository.isBiometricEnabled && isBiometricAvailable()) {
            launchBiometricPrompt()
        } else {
            showPinUnlockDialog()
        }
    }

    private fun isBiometricAvailable(): Boolean {
        val mgr = BiometricManager.from(this)
        val res = mgr.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK
        )
        return res == BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun launchBiometricPrompt() {
        if (!canShowWindowUi()) return
        if (!repository.isBiometricEnabled || !isBiometricAvailable()) {
            showPinUnlockDialog()
            return
        }

        cancelActiveBiometricPrompt()
        val executor = ContextCompat.getMainExecutor(this)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (!canShowWindowUi()) return
                isUnlocked = true
                repository.setSessionUnlocked(true)
                dismissActiveDialog()
                renderVaultVisibility()
                loadAndRenderNotes()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (!canShowWindowUi()) return
                if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_LOCKOUT ||
                    errorCode == BiometricPrompt.ERROR_LOCKOUT_PERMANENT ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                ) {
                    showPinUnlockDialog()
                }
            }

            override fun onAuthenticationFailed() {
                if (!canShowWindowUi()) return
                showSnackbar("Biometric not recognized")
            }
        }

        val prompt = try {
            BiometricPrompt(this, executor, callback)
        } catch (_: IllegalStateException) {
            return
        }
        activeBiometricPrompt = prompt

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Notes Vault")
            .setSubtitle("Authenticate with biometrics")
            .setNegativeButtonText("Use PIN")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            .build()

        try {
            prompt.authenticate(info)
        } catch (_: IllegalStateException) {
            showPinUnlockDialog()
        } catch (_: WindowManager.BadTokenException) {
            // Activity token invalid; safely ignore
        }
    }

    private fun cancelActiveBiometricPrompt() {
        try {
            activeBiometricPrompt?.cancelAuthentication()
        } catch (_: IllegalStateException) {
            // Ignore if already detached
        }
        activeBiometricPrompt = null
    }

    private fun showPinUnlockDialog() {
        if (!canShowWindowUi()) return
        dismissActiveDialog()

        val dialog = Dialog(this, R.style.Theme_Calculator_ObsidianDialog)
        val dlgBinding = DialogVaultPinUnlockBinding.inflate(layoutInflater)
        dialog.setContentView(dlgBinding.root)
        configureObsidianDialogWindow(dialog, secure = true)

        val bioAvailable = repository.isBiometricEnabled && isBiometricAvailable()
        dlgBinding.btnUnlockBioShortcut.visibility = if (bioAvailable) View.VISIBLE else View.GONE

        dlgBinding.btnUnlockBioShortcut.setOnClickListener {
            UiUtils.performHaptic(it)
            dismissActiveDialog()
            launchBiometricPrompt()
        }

        dlgBinding.btnPinCancel.setOnClickListener {
            UiUtils.performHaptic(it)
            dismissActiveDialog()
        }

        val attemptUnlock = {
            val pinChars = dlgBinding.etUnlockPin.text?.toString()?.toCharArray() ?: CharArray(0)
            if (pinChars.size < NotesRepository.MIN_PIN_LENGTH) {
                HapticEngine.reject(dlgBinding.btnPinConfirm)
                dlgBinding.tvUnlockError.text = "Enter your 4–8 digit PIN"
                dlgBinding.tvUnlockError.visibility = View.VISIBLE
            } else {
                dlgBinding.tvUnlockError.visibility = View.GONE
                dlgBinding.btnPinConfirm.isEnabled = false
                repository.verifyPinAsync(pinChars, ioCancelled) { verified ->
                    if (!canShowWindowUi() || !dialog.isShowing) return@verifyPinAsync
                    dlgBinding.btnPinConfirm.isEnabled = true
                    if (verified) {
                        HapticEngine.confirm(dlgBinding.btnPinConfirm)
                        isUnlocked = true
                        repository.setSessionUnlocked(true)
                        dismissActiveDialog()
                        renderVaultVisibility()
                        loadAndRenderNotes()
                    } else {
                        HapticEngine.reject(dlgBinding.btnPinConfirm)
                        dlgBinding.tvUnlockError.text = "Incorrect PIN"
                        dlgBinding.tvUnlockError.visibility = View.VISIBLE
                        dlgBinding.etUnlockPin.setText("")
                    }
                }
            }
        }

        dlgBinding.btnPinConfirm.setOnClickListener {
            UiUtils.performHaptic(it)
            attemptUnlock()
        }

        dlgBinding.etUnlockPin.setOnEditorActionListener { _, _, _ ->
            attemptUnlock()
            true
        }

        showDialogSafely(dialog)
    }

    private fun showConfigureLockDialog() {
        if (!canShowWindowUi()) return
        dismissActiveDialog()

        val dialog = Dialog(this, R.style.Theme_Calculator_ObsidianDialog)
        val dlgBinding = DialogVaultLockConfigBinding.inflate(layoutInflater)
        dialog.setContentView(dlgBinding.root)
        configureObsidianDialogWindow(dialog, secure = true)

        val currentlyLocked = repository.isLockEnabled
        val bioSupported = isBiometricAvailable()
        var bioSelected = if (currentlyLocked) repository.isBiometricEnabled && bioSupported else false

        if (currentlyLocked) {
            dlgBinding.tvLockConfigTitle.text = "Vault Lock Settings"
            dlgBinding.tvLockConfigSub.text = "Update PIN, toggle biometrics, or disable vault lock."
            dlgBinding.etCurrentPin.visibility = View.VISIBLE
            dlgBinding.btnDisableLock.visibility = View.VISIBLE
        } else {
            dlgBinding.tvLockConfigTitle.text = "Enable Vault Lock"
            dlgBinding.tvLockConfigSub.text = "Set a 4–8 digit PIN to protect your encrypted notes."
            dlgBinding.etCurrentPin.visibility = View.GONE
            dlgBinding.btnDisableLock.visibility = View.GONE
        }

        fun renderBioToggleUi() {
            if (!bioSupported) {
                bioSelected = false
                dlgBinding.tvBiometricSupportHint.text = "No biometrics enrolled on device"
                dlgBinding.tvBiometricStatePill.text = "N/A"
                dlgBinding.tvBiometricStatePill.setBackgroundResource(R.drawable.bg_memory_pill)
                dlgBinding.tvBiometricStatePill.setTextColor(
                    ContextCompat.getColor(this, R.color.text_secondary)
                )
            } else if (bioSelected) {
                dlgBinding.tvBiometricSupportHint.text = "Fingerprint / face unlock active"
                dlgBinding.tvBiometricStatePill.text = "ON"
                dlgBinding.tvBiometricStatePill.setBackgroundResource(R.drawable.bg_memory_pill_active)
                dlgBinding.tvBiometricStatePill.setTextColor(
                    ContextCompat.getColor(this, R.color.accent_equals)
                )
            } else {
                dlgBinding.tvBiometricSupportHint.text = "PIN only (biometrics disabled)"
                dlgBinding.tvBiometricStatePill.text = "OFF"
                dlgBinding.tvBiometricStatePill.setBackgroundResource(R.drawable.bg_memory_pill)
                dlgBinding.tvBiometricStatePill.setTextColor(
                    ContextCompat.getColor(this, R.color.text_secondary)
                )
            }
        }
        renderBioToggleUi()

        dlgBinding.rowBiometricToggle.setOnClickListener {
            UiUtils.performHaptic(it)
            if (!bioSupported) {
                dlgBinding.tvLockConfigError.text = "Biometric hardware unavailable or not enrolled"
                dlgBinding.tvLockConfigError.visibility = View.VISIBLE
                return@setOnClickListener
            }
            dlgBinding.tvLockConfigError.visibility = View.GONE
            bioSelected = !bioSelected
            renderBioToggleUi()
        }

        dlgBinding.btnLockConfigCancel.setOnClickListener {
            UiUtils.performHaptic(it)
            dismissActiveDialog()
        }

        dlgBinding.btnDisableLock.setOnClickListener {
            UiUtils.performHaptic(it)
            val currentChars = dlgBinding.etCurrentPin.text?.toString()?.toCharArray() ?: CharArray(0)
            if (currentChars.isEmpty()) {
                dlgBinding.tvLockConfigError.text = "Enter current PIN to disable lock"
                dlgBinding.tvLockConfigError.visibility = View.VISIBLE
                return@setOnClickListener
            }
            dlgBinding.tvLockConfigError.visibility = View.GONE
            dlgBinding.btnDisableLock.isEnabled = false
            repository.verifyPinAsync(currentChars, ioCancelled) { verified ->
                if (!canShowWindowUi() || !dialog.isShowing) return@verifyPinAsync
                dlgBinding.btnDisableLock.isEnabled = true
                if (verified) {
                    repository.disableLock()
                    isUnlocked = true
                    repository.setSessionUnlocked(true)
                    updateSecureWindowFlag()
                    updateLockIcon()
                    dismissActiveDialog()
                    renderVaultVisibility()
                    showSnackbar("Vault lock disabled")
                } else {
                    dlgBinding.tvLockConfigError.text = "Current PIN is incorrect"
                    dlgBinding.tvLockConfigError.visibility = View.VISIBLE
                }
            }
        }

        dlgBinding.btnLockConfigSave.setOnClickListener {
            UiUtils.performHaptic(it)
            val currentPinStr = dlgBinding.etCurrentPin.text?.toString().orEmpty()
            val newPinStr = dlgBinding.etNewPin.text?.toString().orEmpty()
            val confirmPinStr = dlgBinding.etConfirmPin.text?.toString().orEmpty()

            if (currentlyLocked && currentPinStr.isEmpty()) {
                dlgBinding.tvLockConfigError.text = "Enter current PIN to apply changes"
                dlgBinding.tvLockConfigError.visibility = View.VISIBLE
                return@setOnClickListener
            }

            // Allow updating ONLY biometric toggle when New PIN & Confirm PIN are both left blank on an existing lock
            val changingPin = newPinStr.isNotEmpty() || confirmPinStr.isNotEmpty() || !currentlyLocked
            if (changingPin) {
                if (newPinStr.length < NotesRepository.MIN_PIN_LENGTH) {
                    dlgBinding.tvLockConfigError.text = "PIN must be at least 4 digits"
                    dlgBinding.tvLockConfigError.visibility = View.VISIBLE
                    return@setOnClickListener
                }
                if (newPinStr != confirmPinStr) {
                    dlgBinding.tvLockConfigError.text = "PINs do not match"
                    dlgBinding.tvLockConfigError.visibility = View.VISIBLE
                    return@setOnClickListener
                }
            }

            dlgBinding.tvLockConfigError.visibility = View.GONE
            dlgBinding.btnLockConfigSave.isEnabled = false

            if (currentlyLocked) {
                repository.verifyPinAsync(currentPinStr.toCharArray(), ioCancelled) { verified ->
                    if (!canShowWindowUi() || !dialog.isShowing) return@verifyPinAsync
                    if (!verified) {
                        dlgBinding.btnLockConfigSave.isEnabled = true
                        dlgBinding.tvLockConfigError.text = "Current PIN is incorrect"
                        dlgBinding.tvLockConfigError.visibility = View.VISIBLE
                        return@verifyPinAsync
                    }
                    if (changingPin) {
                        repository.configurePinAsync(newPinStr.toCharArray(), bioSelected, ioCancelled) { saved ->
                            if (!canShowWindowUi() || !dialog.isShowing) return@configurePinAsync
                            dlgBinding.btnLockConfigSave.isEnabled = true
                            if (saved) {
                                isUnlocked = true
                                repository.setSessionUnlocked(true)
                                updateSecureWindowFlag()
                                updateLockIcon()
                                dismissActiveDialog()
                                showSnackbar("Vault security updated")
                            }
                        }
                    } else {
                        repository.setBiometricEnabled(bioSelected)
                        dlgBinding.btnLockConfigSave.isEnabled = true
                        updateLockIcon()
                        dismissActiveDialog()
                        showSnackbar(
                            if (bioSelected) "Biometric unlock enabled" else "Biometric unlock disabled"
                        )
                    }
                }
            } else {
                repository.configurePinAsync(newPinStr.toCharArray(), bioSelected, ioCancelled) { saved ->
                    if (!canShowWindowUi() || !dialog.isShowing) return@configurePinAsync
                    dlgBinding.btnLockConfigSave.isEnabled = true
                    if (saved) {
                        isUnlocked = true
                        repository.setSessionUnlocked(true)
                        updateSecureWindowFlag()
                        updateLockIcon()
                        dismissActiveDialog()
                        showSnackbar("Vault lock enabled")
                    }
                }
            }
        }

        showDialogSafely(dialog)
    }

    private fun updateSecureWindowFlag() {
        val w = window ?: return
        if (repository.isLockEnabled) {
            w.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun configureObsidianDialogWindow(dialog: Dialog, secure: Boolean) {
        dialog.window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) {
                @Suppress("DEPRECATION")
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
            if (secure) {
                addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            val rootWidthPx = binding.rootNotesCanvas.width
            val baseWidthPx = if (rootWidthPx > 0) rootWidthPx else resources.displayMetrics.widthPixels
            val widthPx = (baseWidthPx * 0.90f).toInt()
                .coerceAtMost(UiUtils.dpToPx(this@NotesActivity, 400f))
            setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun showDialogSafely(dialog: Dialog) {
        if (!canShowWindowUi()) return
        try {
            activeDialog = dialog
            dialog.show()
        } catch (_: WindowManager.BadTokenException) {
            activeDialog = null
        } catch (_: IllegalStateException) {
            activeDialog = null
        }
    }

    private fun dismissActiveDialog() {
        val dlg = activeDialog
        activeDialog = null
        if (dlg != null && dlg.isShowing) {
            try {
                dlg.dismiss()
            } catch (_: IllegalArgumentException) {
                // Window already detached
            }
        }
    }

    private fun canShowWindowUi(): Boolean {
        return !isFinishing && !isDestroyed && !isStateSaved
    }

    private fun loadAndRenderNotes() {
        repository.loadNotesAsync(ioCancelled) { result ->
            if (isFinishing || isDestroyed) return@loadNotesAsync
            notesLoadedOnce = true
            result.onSuccess {
                applySearchFilter()
            }.onFailure {
                showSnackbar("Unable to decrypt vault")
                applySearchFilter()
            }
        }
    }

    private fun applySearchFilter() {
        val filtered = repository.search(currentQuery)
        adapter.submitList(filtered)
        if (filtered.isEmpty()) {
            binding.rvNotes.visibility = View.GONE
            binding.emptyNotesContainer.visibility = View.VISIBLE
            if (currentQuery.isBlank()) {
                binding.tvEmptyNotesTitle.text = "Encrypted Notes Vault"
                binding.tvEmptyNotesSub.text =
                    "All notes are encrypted and stored privately on your device."
            } else {
                binding.tvEmptyNotesTitle.text = "No matching notes"
                binding.tvEmptyNotesSub.text = "Try a different search keyword."
            }
        } else {
            binding.emptyNotesContainer.visibility = View.GONE
            binding.rvNotes.visibility = View.VISIBLE
        }
    }

    private fun openNoteEditor(noteId: String?) {
        val intent = Intent(this, NoteEditorActivity::class.java).apply {
            if (noteId != null) {
                putExtra(NoteEditorActivity.EXTRA_NOTE_ID, noteId)
            }
        }
        startActivity(intent)
    }

    private fun showSnackbar(message: String) {
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        val snackbar = binding.tvNotesSnackbar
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
        mainHandler.postDelayed(hideSnackbarRunnable, 1600L)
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
        private const val STATE_UNLOCKED = "state_vault_unlocked"
        private const val STATE_QUERY = "state_vault_query"
    }
}
