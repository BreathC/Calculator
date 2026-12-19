package com.calc.pvt.tools

import android.app.DatePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.calc.pvt.R
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolAgeDateBinding
import com.calc.pvt.tools.engine.DateDiffEngine
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Age & Date Difference Calculator using [java.time.LocalDate].
 * - Tab 1 (default): Date Difference (Y/M/D, Total Days, Weeks, Working Days)
 * - Tab 2: Age Calculator (Current Age, Next Birthday Countdown, Born Weekday, Totals)
 */
class AgeDateActivity : BaseDailyToolActivity() {

    private lateinit var contentBinding: LayoutToolAgeDateBinding

    private var activeTab = TAB_DATE_DIFF
    private var diffFromDate: LocalDate = LocalDate.now().minusMonths(3)
    private var diffToDate: LocalDate = LocalDate.now()
    private var ageBirthDate: LocalDate = LocalDate.of(1998, 6, 15)
    private var ageReferenceDate: LocalDate = LocalDate.now()

    private var activePickerDialog: DatePickerDialog? = null
    private val displayFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)

    override fun getToolTitle(): String = "Age & Date Difference"

    override fun onCreateToolContent(inflater: LayoutInflater, container: ViewGroup): View {
        contentBinding = LayoutToolAgeDateBinding.inflate(inflater, container, false)
        return contentBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState != null) {
            activeTab = savedInstanceState.getInt(STATE_ACTIVE_TAB, TAB_DATE_DIFF)
            diffFromDate = LocalDate.ofEpochDay(
                savedInstanceState.getLong(STATE_DIFF_FROM, diffFromDate.toEpochDay())
            )
            diffToDate = LocalDate.ofEpochDay(
                savedInstanceState.getLong(STATE_DIFF_TO, diffToDate.toEpochDay())
            )
            ageBirthDate = LocalDate.ofEpochDay(
                savedInstanceState.getLong(STATE_AGE_BIRTH, ageBirthDate.toEpochDay())
            )
            ageReferenceDate = LocalDate.ofEpochDay(
                savedInstanceState.getLong(STATE_AGE_REF, ageReferenceDate.toEpochDay())
            )
        } else {
            val requestedTab = intent.getIntExtra(EXTRA_INITIAL_TAB, TAB_DATE_DIFF)
            activeTab = if (requestedTab == TAB_AGE) TAB_AGE else TAB_DATE_DIFF
        }

        setupControls()
        updateTabAndDateLabels()
        recalculate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_ACTIVE_TAB, activeTab)
        outState.putLong(STATE_DIFF_FROM, diffFromDate.toEpochDay())
        outState.putLong(STATE_DIFF_TO, diffToDate.toEpochDay())
        outState.putLong(STATE_AGE_BIRTH, ageBirthDate.toEpochDay())
        outState.putLong(STATE_AGE_REF, ageReferenceDate.toEpochDay())
    }

    override fun onPause() {
        dismissPickerSafely()
        super.onPause()
    }

    override fun onDestroy() {
        dismissPickerSafely()
        super.onDestroy()
    }

    private fun setupControls() {
        contentBinding.tabDateDiff.setOnClickListener {
            UiUtils.performHaptic(it)
            activeTab = TAB_DATE_DIFF
            updateTabAndDateLabels()
            recalculate()
        }

        contentBinding.tabAgeCalc.setOnClickListener {
            UiUtils.performHaptic(it)
            activeTab = TAB_AGE
            updateTabAndDateLabels()
            recalculate()
        }

        contentBinding.btnPickDate1.setOnClickListener {
            UiUtils.performHaptic(it)
            val current = if (activeTab == TAB_DATE_DIFF) diffFromDate else ageBirthDate
            openDatePicker(current) { picked ->
                if (activeTab == TAB_DATE_DIFF) {
                    diffFromDate = picked
                } else {
                    ageBirthDate = picked
                }
                updateTabAndDateLabels()
                recalculate()
            }
        }

        contentBinding.btnPickDate2.setOnClickListener {
            UiUtils.performHaptic(it)
            val current = if (activeTab == TAB_DATE_DIFF) diffToDate else ageReferenceDate
            openDatePicker(current) { picked ->
                if (activeTab == TAB_DATE_DIFF) {
                    diffToDate = picked
                } else {
                    ageReferenceDate = picked
                }
                updateTabAndDateLabels()
                recalculate()
            }
        }
    }

    private fun updateTabAndDateLabels() {
        if (activeTab == TAB_DATE_DIFF) {
            styleSegmentedToggle(contentBinding.tabDateDiff, contentBinding.tabAgeCalc)
            contentBinding.tvDate1Label.text = "From Date"
            contentBinding.tvDate2Label.text = "To Date"
            contentBinding.tvDate1Value.text = diffFromDate.format(displayFormatter)
            contentBinding.tvDate2Value.text = diffToDate.format(displayFormatter)
        } else {
            styleSegmentedToggle(contentBinding.tabAgeCalc, contentBinding.tabDateDiff)
            contentBinding.tvDate1Label.text = "Date of Birth"
            contentBinding.tvDate2Label.text = "Age At Date"
            contentBinding.tvDate1Value.text = ageBirthDate.format(displayFormatter)
            contentBinding.tvDate2Value.text = ageReferenceDate.format(displayFormatter)
        }
    }

    private fun openDatePicker(initial: LocalDate, onPicked: (LocalDate) -> Unit) {
        if (isFinishing || isDestroyed) return
        dismissPickerSafely()
        val dialog = DatePickerDialog(
            this,
            R.style.Theme_Calculator_DatePicker,
            { _, year, monthZeroBased, dayOfMonth ->
                val resolved = DateDiffEngine.safeLocalDate(year, monthZeroBased + 1, dayOfMonth)
                if (resolved != null) {
                    onPicked(resolved)
                } else {
                    showSnackbar("Invalid calendar date")
                }
            },
            initial.year,
            initial.monthValue - 1,
            initial.dayOfMonth
        )
        try {
            activePickerDialog = dialog
            dialog.show()
        } catch (_: android.view.WindowManager.BadTokenException) {
            activePickerDialog = null
        } catch (_: IllegalStateException) {
            activePickerDialog = null
        }
    }

    private fun dismissPickerSafely() {
        val dlg = activePickerDialog
        activePickerDialog = null
        if (dlg != null && dlg.isShowing) {
            try {
                dlg.dismiss()
            } catch (_: IllegalArgumentException) {
                // Window already detached
            }
        }
    }

    override fun recalculate() {
        if (!::contentBinding.isInitialized) return
        setSplitBar(visible = false)

        if (activeTab == TAB_DATE_DIFF) {
            val res = DateDiffEngine.calculateDateDiff(diffFromDate, diffToDate)
            val heroSummary = buildPeriodSummary(res.years, res.months, res.days)
            val badge = if (res.isReversedOrder) "Swapped range" else "${formatCount(res.totalDays)} days"

            setHeroResult(
                label = "Date Difference",
                valueText = heroSummary,
                badgeText = badge
            )
            setMetricRow(1, "Total Days", formatCount(res.totalDays))
            setMetricRow(2, "Total Weeks", "${formatCount(res.totalWeeks)} wks ${res.remainderDays}d")
            setMetricRow(3, "Working Days (Mon–Fri)", formatCount(res.workingDays))
            setMetricRow(4, null, null)
        } else {
            when (val res = DateDiffEngine.calculateAge(ageBirthDate, ageReferenceDate)) {
                is DateDiffEngine.AgeResult.Error -> {
                    setHeroResult("Age", res.message, isError = true)
                    setMetricRow(1, null, null)
                    setMetricRow(2, null, null)
                    setMetricRow(3, null, null)
                    setMetricRow(4, null, null)
                }
                is DateDiffEngine.AgeResult.Success -> {
                    val bdayText = if (res.nextBirthdayDays == 0L) {
                        "Today!"
                    } else {
                        "${formatCount(res.nextBirthdayDays)} days"
                    }
                    val bornDay = res.bornWeekday.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

                    setHeroResult(
                        label = "Current Age",
                        valueText = buildPeriodSummary(res.years, res.months, res.days),
                        badgeText = "Born $bornDay"
                    )
                    setMetricRow(1, "Next Birthday", bdayText)
                    setMetricRow(2, "Total Months Lived", formatCount(res.totalMonths))
                    setMetricRow(3, "Total Weeks Lived", formatCount(res.totalWeeks))
                    setMetricRow(4, "Total Days Lived", formatCount(res.totalDays))
                }
            }
        }
    }

    private fun buildPeriodSummary(years: Int, months: Int, days: Int): String {
        return "${years}y ${months}m ${days}d"
    }

    private fun formatCount(count: Long): String {
        return formatNumber(BigDecimal.valueOf(count), precision = 0)
    }

    companion object {
        const val EXTRA_INITIAL_TAB = "extra_age_date_tab"
        const val TAB_DATE_DIFF = 0
        const val TAB_AGE = 1

        private const val STATE_ACTIVE_TAB = "state_age_date_tab"
        private const val STATE_DIFF_FROM = "state_diff_from"
        private const val STATE_DIFF_TO = "state_diff_to"
        private const val STATE_AGE_BIRTH = "state_age_birth"
        private const val STATE_AGE_REF = "state_age_ref"
    }
}
