package ru.spliterash.core.util

import java.time.Instant
import java.time.ZoneId
import java.time.YearMonth
import java.time.temporal.IsoFields

enum class PeriodUnit { DAY, ISO_WEEK, MONTH }

/** The stable key of the period an instant falls into, with the border of the period in the given zone: `2026-12-19`, `2026-W51`, `2026-12`. */
object PeriodKey {
    fun of(instant: Instant, unit: PeriodUnit, zone: ZoneId): String {
        val date = instant.atZone(zone).toLocalDate()
        return when (unit) {
            PeriodUnit.DAY -> date.toString()
            PeriodUnit.ISO_WEEK -> "%04d-W%02d".format(date.get(IsoFields.WEEK_BASED_YEAR), date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
            PeriodUnit.MONTH -> YearMonth.from(date).toString()
        }
    }
}
