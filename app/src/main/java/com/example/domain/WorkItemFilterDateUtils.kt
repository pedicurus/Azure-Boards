package com.example.domain

import com.example.domain.WorkItemFilterModels.DateFilterPreset
import java.util.Calendar
import java.util.Locale

/**
 * Pure Kotlin Gregorian calendar helpers for Azure DevOps date/time filtering.
 * Uses civil-day arithmetic instead of java.time so minSdk 24 stays warning-free and deterministic.
 */
object WorkItemFilterDateUtils {

    private const val MILLIS_PER_DAY = 86_400_000L
    const val MIN_VALID_EPOCH_DAY = -25_567L // 1900-01-01
    const val MAX_VALID_EPOCH_DAY = 84_005L  // 2199-12-31

    private val ISO_DATE_PREFIX_REGEX =
        Regex("^(\\d{4})-(\\d{2})-(\\d{2})(?:$|T\\d{2}:\\d{2}(?::\\d{2}(?:\\.\\d{1,7})?)?(?:Z|[+-]\\d{2}:?\\d{2})?$)")

    private val SHORT_MONTHS = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    )

    fun isIsoDateString(raw: String?): Boolean {
        return parseIsoDateToEpochDay(raw) != null
    }

    /**
     * Parses an ISO-8601 date (`YYYY-MM-DD`) or Azure DevOps UTC timestamp
     * (`YYYY-MM-DDTHH:mm:ssZ`) into a UTC epoch day (`1970-01-01` = 0).
     */
    fun parseIsoDateToEpochDay(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        val match = ISO_DATE_PREFIX_REGEX.matchEntire(trimmed) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        if (!isValidCivilDate(year, month, day)) return null
        val epochDay = daysFromCivil(year, month, day)
        return epochDay.takeIf { it in MIN_VALID_EPOCH_DAY..MAX_VALID_EPOCH_DAY }
    }

    fun formatEpochDayToIso(epochDay: Long): String {
        val (year, month, day) = civilFromDays(epochDay)
        return String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
    }

    fun formatEpochDayShort(epochDay: Long, referenceEpochDay: Long = currentLocalEpochDay()): String {
        val (year, month, day) = civilFromDays(epochDay)
        val (refYear, _, _) = civilFromDays(referenceEpochDay)
        val monthLabel = SHORT_MONTHS[(month - 1).coerceIn(0, 11)]
        return if (year == refYear) {
            "$monthLabel $day"
        } else {
            "$monthLabel $day, $year"
        }
    }

    fun epochMillisToEpochDay(epochMillis: Long): Long {
        return Math.floorDiv(epochMillis, MILLIS_PER_DAY)
    }

    fun epochDayToEpochMillis(epochDay: Long): Long {
        return epochDay * MILLIS_PER_DAY
    }

    fun currentLocalEpochDay(): Long {
        val cal = Calendar.getInstance()
        return daysFromCivil(
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    /** Returns an inclusive `(startEpochDay, endEpochDay)` pair for [preset] relative to [todayEpochDay]. */
    fun resolvePresetRange(preset: DateFilterPreset, todayEpochDay: Long): Pair<Long, Long> {
        return when (preset) {
            DateFilterPreset.TODAY -> todayEpochDay to todayEpochDay
            DateFilterPreset.LAST_7_DAYS -> (todayEpochDay - 6L) to todayEpochDay
            DateFilterPreset.LAST_30_DAYS -> (todayEpochDay - 29L) to todayEpochDay
            DateFilterPreset.THIS_MONTH -> {
                val (year, month, _) = civilFromDays(todayEpochDay)
                daysFromCivil(year, month, 1) to todayEpochDay
            }
        }
    }

    fun sanitizeEpochDay(epochDay: Long?): Long? {
        return epochDay?.takeIf { it in MIN_VALID_EPOCH_DAY..MAX_VALID_EPOCH_DAY }
    }

    private fun isValidCivilDate(year: Int, month: Int, day: Int): Boolean {
        if (year !in 1900..2199) return false
        if (month !in 1..12) return false
        val maxDay = when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if (isLeapYear(year)) 29 else 28
            else -> return false
        }
        return day in 1..maxDay
    }

    private fun isLeapYear(year: Int): Boolean {
        return (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
    }

    /** Howard Hinnant's civil-to-days algorithm (exact proleptic Gregorian epoch days). */
    fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = year.toLong() - if (month <= 2) 1L else 0L
        val era = (if (y >= 0L) y else y - 399L) / 400L
        val yoe = y - era * 400L
        val m = month.toLong()
        val doy = (153L * (m + if (m > 2L) -3L else 9L) + 2L) / 5L + day.toLong() - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        return era * 146_097L + doe - 719_468L
    }

    /** Howard Hinnant's days-to-civil inverse algorithm returning `(year, month, day)`. */
    fun civilFromDays(epochDay: Long): Triple<Int, Int, Int> {
        val z = epochDay + 719_468L
        val era = (if (z >= 0L) z else z - 146_096L) / 146_097L
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1460L + doe / 36_524L - doe / 146_096L) / 365L
        val y = yoe + era * 400L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val d = doy - (153L * mp + 2L) / 5L + 1L
        val m = mp + if (mp < 10L) 3L else -9L
        val finalYear = y + if (m <= 2L) 1L else 0L
        return Triple(finalYear.toInt(), m.toInt(), d.toInt())
    }
}
