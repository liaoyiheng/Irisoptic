package app.irisoptic.uimobile.explore

import androidx.compose.runtime.Immutable
import java.util.Calendar
import java.util.Locale

/**
 * Pure `minSdk = 23` safe calendar date representation (`year`, 1-based `month`, 1-based `day`)
 * backed by [Calendar] without requiring `java.time` desugaring.
 */
@Immutable
data class ExploreDate(
    val year: Int,
    val month: Int,
    val day: Int,
) : Comparable<ExploreDate> {
    override fun compareTo(other: ExploreDate): Int {
        if (year != other.year) return year.compareTo(other.year)
        if (month != other.month) return month.compareTo(other.month)
        return day.compareTo(other.day)
    }

    fun isoString(): String = String.format(Locale.US, "%04d-%02d-%02d", year, month, day)

    fun yearMonthString(): String = String.format(Locale.US, "%04d-%02d", year, month)

    fun firstDayOfMonth(): ExploreDate = ExploreDate(year = year, month = month, day = 1)

    fun lastDayOfMonth(): ExploreDate = ExploreDate(
        year = year,
        month = month,
        day = daysInMonth(year, month),
    )

    fun shiftDays(delta: Int): ExploreDate {
        val cal = toCalendar()
        cal.add(Calendar.DAY_OF_MONTH, delta)
        return fromCalendar(cal)
    }

    fun shiftMonths(delta: Int): ExploreDate {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, delta)
        }
        val targetYear = cal.get(Calendar.YEAR)
        val targetMonth = cal.get(Calendar.MONTH) + 1
        val clampedDay = day.coerceAtMost(daysInMonth(targetYear, targetMonth))
        return ExploreDate(targetYear, targetMonth, clampedDay)
    }

    /** Returns Monday = 1 .. Sunday = 7. */
    fun weekdayNumber(): Int {
        val dow = toCalendar().get(Calendar.DAY_OF_WEEK)
        return when (dow) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            else -> 7
        }
    }

    fun weekdayLabel(): String = WeekdayLabels.getOrElse(weekdayNumber() - 1) { "周一" }

    fun formatMonthTitle(): String = "${year} 年 ${month} 月"

    fun formatDayTitle(): String = "${month} 月 ${day} 日"

    fun formatFullDate(): String = "${year} 年 ${month} 月 ${day} 日"

    private fun toCalendar(): Calendar = Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month - 1)
        set(Calendar.DAY_OF_MONTH, day)
        set(Calendar.HOUR_OF_DAY, 12)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    companion object {
        val WeekdayLabels: List<String> = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
        val WeekdayShortLabels: List<String> = listOf("一", "二", "三", "四", "五", "六", "日")

        fun today(): ExploreDate = fromCalendar(Calendar.getInstance())

        fun currentYear(): Int = Calendar.getInstance().get(Calendar.YEAR)

        fun parseIso(raw: String?): ExploreDate? {
            if (raw.isNullOrBlank()) return null
            val prefix = raw.trim().take(10)
            if (prefix.length < 10 || prefix[4] != '-' || prefix[7] != '-') return null
            val y = prefix.substring(0, 4).toIntOrNull() ?: return null
            val m = prefix.substring(5, 7).toIntOrNull() ?: return null
            val d = prefix.substring(8, 10).toIntOrNull() ?: return null
            if (m !in 1..12) return null
            val maxDay = daysInMonth(y, m)
            if (d !in 1..maxDay) return null
            return ExploreDate(y, m, d)
        }

        fun daysInMonth(year: Int, month: Int): Int {
            val cal = Calendar.getInstance().apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, (month - 1).coerceIn(0, 11))
                set(Calendar.DAY_OF_MONTH, 1)
            }
            return cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        }

        /** Monday = 1 .. Sunday = 7 for the 1st of [year]/[month]. */
        fun firstWeekdayOfMonth(year: Int, month: Int): Int =
            ExploreDate(year = year, month = month, day = 1).weekdayNumber()

        /**
         * Builds the 7-column calendar cells for [year]/[month], padded with `null` leading slots
         * so Monday sits in column 0.
         */
        fun monthGridCells(year: Int, month: Int): List<ExploreDate?> {
            val leadingNulls = (firstWeekdayOfMonth(year, month) - 1).coerceIn(0, 6)
            val totalDays = daysInMonth(year, month)
            return buildList(leadingNulls + totalDays) {
                repeat(leadingNulls) { add(null) }
                for (day in 1..totalDays) {
                    add(ExploreDate(year = year, month = month, day = day))
                }
            }
        }

        private fun fromCalendar(cal: Calendar): ExploreDate = ExploreDate(
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH),
        )
    }
}
