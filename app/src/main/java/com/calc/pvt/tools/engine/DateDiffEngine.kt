package com.calc.pvt.tools.engine

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Period
import java.time.temporal.ChronoUnit

/**
 * Pure-Kotlin [java.time.LocalDate] Age & Date Difference engine with O(1) working-days
 * calculation and safe leap-year / Feb 29 handling.
 */
object DateDiffEngine {

    data class DateDiffResult(
        val years: Int,
        val months: Int,
        val days: Int,
        val totalDays: Long,
        val totalWeeks: Long,
        val remainderDays: Int,
        val workingDays: Long,
        val isReversedOrder: Boolean
    )

    sealed class AgeResult {
        data class Success(
            val years: Int,
            val months: Int,
            val days: Int,
            val nextBirthdayDays: Long,
            val bornWeekday: DayOfWeek,
            val totalMonths: Long,
            val totalWeeks: Long,
            val totalDays: Long
        ) : AgeResult()

        data class Error(val message: String) : AgeResult()
    }

    fun safeLocalDate(year: Int, month: Int, dayOfMonth: Int): LocalDate? {
        return try {
            LocalDate.of(year, month, dayOfMonth)
        } catch (_: DateTimeException) {
            null
        }
    }

    fun calculateDateDiff(fromDate: LocalDate, toDate: LocalDate): DateDiffResult {
        val reversed = fromDate.isAfter(toDate)
        val start = if (reversed) toDate else fromDate
        val end = if (reversed) fromDate else toDate

        val period = Period.between(start, end)
        val totalDays = ChronoUnit.DAYS.between(start, end)
        val totalWeeks = totalDays / 7L
        val remainderDays = (totalDays % 7L).toInt()
        val workingDays = countWorkingDays(start, end, totalDays)

        return DateDiffResult(
            years = period.years,
            months = period.months,
            days = period.days,
            totalDays = totalDays,
            totalWeeks = totalWeeks,
            remainderDays = remainderDays,
            workingDays = workingDays,
            isReversedOrder = reversed
        )
    }

    fun calculateAge(birthDate: LocalDate, referenceDate: LocalDate = LocalDate.now()): AgeResult {
        if (birthDate.isAfter(referenceDate)) {
            return AgeResult.Error("Birth date cannot be in the future")
        }

        val period = Period.between(birthDate, referenceDate)
        val totalDays = ChronoUnit.DAYS.between(birthDate, referenceDate)
        val totalMonths = ChronoUnit.MONTHS.between(birthDate, referenceDate)
        val totalWeeks = totalDays / 7L

        val nextBirthday = resolveNextBirthday(birthDate, referenceDate)
        val nextBirthdayDays = ChronoUnit.DAYS.between(referenceDate, nextBirthday)

        return AgeResult.Success(
            years = period.years,
            months = period.months,
            days = period.days,
            nextBirthdayDays = nextBirthdayDays,
            bornWeekday = birthDate.dayOfWeek,
            totalMonths = totalMonths,
            totalWeeks = totalWeeks,
            totalDays = totalDays
        )
    }

    private fun resolveNextBirthday(birthDate: LocalDate, referenceDate: LocalDate): LocalDate {
        // LocalDate.withYear() safely clamps Feb 29 to Feb 28 in non-leap years (no DateTimeException)
        val thisYearBday = birthDate.withYear(referenceDate.year)
        return if (!thisYearBday.isBefore(referenceDate)) {
            thisYearBday
        } else {
            birthDate.withYear(referenceDate.year + 1)
        }
    }

    private fun countWorkingDays(start: LocalDate, end: LocalDate, totalDays: Long): Long {
        if (totalDays <= 0L) return 0L
        val fullWeeks = totalDays / 7L
        val rem = (totalDays % 7L).toInt()
        var working = fullWeeks * 5L
        var cursor = end.minusDays(rem.toLong())
        repeat(rem) {
            val dow = cursor.dayOfWeek
            if (dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY) {
                working++
            }
            cursor = cursor.plusDays(1)
        }
        return working
    }
}
