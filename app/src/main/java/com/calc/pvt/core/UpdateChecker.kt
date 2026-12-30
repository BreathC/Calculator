package com.calc.pvt.core

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import com.calc.pvt.R
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Lightweight cold-start GitHub Releases update checker backed by [AppExecutors.networkExecutor]
 * and a non-dismissible matte obsidian force-update [Dialog].
 */
object UpdateChecker {

    const val API_URL = "https://api.github.com/repos/BreathC/Calculator/releases/latest"
    const val FALLBACK_RELEASES_URL = "https://github.com/BreathC/Calculator/releases/latest"
    const val ALLOWED_URL_PREFIX = "https://github.com/BreathC/Calculator/"

    private val VERSION_PATTERN = Regex("^[0-9]+(\\.[0-9]+)*$")
    private val checkedThisSession = AtomicBoolean(false)

    @Volatile
    private var pendingVersion: String? = null

    @Volatile
    private var pendingCurrentVersion: String? = null

    @Volatile
    private var pendingUrl: String = FALLBACK_RELEASES_URL

    private var activeDialogRef: WeakReference<Dialog>? = null

    fun checkOnColdStart(activity: Activity) {
        if (pendingVersion != null) {
            showPendingUpdateIfNeeded(activity)
            return
        }
        if (!checkedThisSession.compareAndSet(false, true)) return

        val appContext = activity.applicationContext
        val currentVersion = normalizeVersion(readInstalledVersionName(appContext))
        if (!VERSION_PATTERN.matches(currentVersion)) return

        val activityRef = WeakReference(activity)
        AppExecutors.runNetwork {
            val result = fetchLatestReleaseBlocking() ?: return@runNetwork
            val (remoteVersion, safeUrl) = result
            if (!isNewerVersion(remoteVersion, currentVersion)) return@runNetwork

            pendingVersion = remoteVersion
            pendingCurrentVersion = currentVersion
            pendingUrl = safeUrl

            AppExecutors.postMain {
                val target = activityRef.get() ?: return@postMain
                showPendingUpdateIfNeeded(target)
            }
        }
    }

    fun showPendingUpdateIfNeeded(activity: Activity) {
        val remoteVer = pendingVersion ?: return
        val currentVer = pendingCurrentVersion ?: return
        if (activity.isFinishing || activity.isDestroyed) return

        val existing = activeDialogRef?.get()
        if (existing != null && existing.isShowing) return

        val dialog = buildUpdateDialog(activity, remoteVer, currentVer, pendingUrl)
        activeDialogRef = WeakReference(dialog)
        runCatching { dialog.show() }
    }

    fun dismissActiveDialog() {
        val dialog = activeDialogRef?.get()
        activeDialogRef = null
        if (dialog != null && dialog.isShowing) {
            runCatching { dialog.dismiss() }
        }
    }

    internal fun normalizeVersion(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed.startsWith('v', ignoreCase = true)) {
            trimmed.substring(1).trim()
        } else {
            trimmed
        }
    }

    internal fun isNewerVersion(remote: String?, current: String?): Boolean {
        val r = normalizeVersion(remote)
        val c = normalizeVersion(current)
        if (!VERSION_PATTERN.matches(r) || !VERSION_PATTERN.matches(c)) return false

        val rParts = r.split('.')
        val cParts = c.split('.')
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val rSeg = rParts.getOrNull(i)?.toLongOrNull() ?: 0L
            val cSeg = cParts.getOrNull(i)?.toLongOrNull() ?: 0L
            if (rSeg != cSeg) return rSeg > cSeg
        }
        return false
    }

    internal fun sanitizeReleaseUrl(rawUrl: String?): String {
        val trimmed = rawUrl?.trim().orEmpty()
        return if (trimmed.startsWith(ALLOWED_URL_PREFIX)) trimmed else FALLBACK_RELEASES_URL
    }

    private fun readInstalledVersionName(context: Context): String? {
        return runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            info.versionName
        }.getOrNull()
    }

    private fun fetchLatestReleaseBlocking(): Pair<String, String>? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(API_URL)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Calculator-Android")
                setRequestProperty("Accept", "application/vnd.github+json")
                connectTimeout = 4500
                readTimeout = 4500
                instanceFollowRedirects = true
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader().use { reader ->
                val buf = CharArray(4096)
                val sb = StringBuilder()
                var total = 0
                while (total < 65536) {
                    val count = reader.read(buf)
                    if (count <= 0) break
                    sb.append(buf, 0, count)
                    total += count
                }
                sb.toString()
            }
            if (body.isBlank()) return null

            val json = JSONObject(body)
            val remoteVersion = normalizeVersion(json.optString("tag_name", ""))
            if (!VERSION_PATTERN.matches(remoteVersion)) return null
            val safeUrl = sanitizeReleaseUrl(json.optString("html_url", ""))
            remoteVersion to safeUrl
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    @SuppressLint("SetTextI18n")
    private fun buildUpdateDialog(
        activity: Activity,
        remoteVersion: String,
        currentVersion: String,
        releaseUrl: String
    ): Dialog {
        val dialog = Dialog(activity, R.style.Theme_Calculator_ObsidianDialog)
        val pad24 = UiUtils.dpToPx(activity, 24f)

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(activity, R.drawable.bg_dialog_obsidian)
            setPadding(pad24, pad24, pad24, pad24)
        }

        val titleView = AppCompatTextView(activity).apply {
            text = "Update Available"
            setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
        }
        card.addView(
            titleView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val bodyView = AppCompatTextView(activity).apply {
            text = "Version v$remoteVersion is ready (you have v$currentVersion).\nPlease update to continue using."
            setTextColor(ContextCompat.getColor(activity, R.color.text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setLineSpacing(UiUtils.dpToPxF(activity, 3f), 1f)
            includeFontPadding = false
        }
        card.addView(
            bodyView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = UiUtils.dpToPx(activity, 10f)
            }
        )

        val ctaBackground = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = UiUtils.dpToPxF(activity, 16f)
            setColor(ContextCompat.getColor(activity, R.color.accent_equals))
        }
        val btnUpdate = AppCompatTextView(activity).apply {
            text = "Update Now"
            setTextColor(ContextCompat.getColor(activity, R.color.canvas_obsidian))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            isClickable = true
            isFocusable = true
            background = ctaBackground
            setOnClickListener { view ->
                HapticEngine.confirm(view)
                runCatching {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, releaseUrl.toUri()))
                }
            }
        }
        card.addView(
            btnUpdate,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                UiUtils.dpToPx(activity, 48f)
            ).apply {
                topMargin = UiUtils.dpToPx(activity, 20f)
            }
        )

        dialog.setContentView(card)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnKeyListener { _, keyCode, _ -> keyCode == KeyEvent.KEYCODE_BACK }

        dialog.window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            val screenW = activity.window?.decorView?.width?.takeIf { it > 0 }
                ?: activity.resources.displayMetrics.widthPixels
            val widthPx = (screenW * 0.88f).roundToInt()
                .coerceAtMost(UiUtils.dpToPx(activity, 360f))
            setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        return dialog
    }
}
