package app.liora.core.domain

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class CopiesToKeepTest {
    @Test
    fun aYearAndAHalfOfDailyCopiesThinnedEveryDay() {
        var copies = emptyList<Instant>()
        var day = LocalDate(2025, 6, 1)
        // A Tuesday.
        val today = LocalDate(2026, 12, 22)
        while (day <= today) {
            copies = keep(copies + at(day))
            day = day.plus(DatePeriod(days = 1))
        }
        val days = copies.map { it.toLocalDateTime(ZONE).date }

        val nightly = (0..6).map { LocalDate(2026, 12, 22 - it) }
        // The Sundays before; this week's is today's, and the last one is among the nightly ones.
        val weekly = listOf(LocalDate(2026, 12, 13), LocalDate(2026, 12, 6))
        val monthly = (11 downTo 1).map { LocalDate(2026, it, 1).plus(DatePeriod(months = 1, days = -1)) }
        assertEquals((nightly + weekly + monthly).sortedDescending(), days)
    }

    @Test
    fun aBreakFromTrainingCostsNoCopies() {
        val copies = (1..9).map { at(LocalDate(2026, 1, it)) }
        // The newest comes months later: the seven days are the last seven that have a copy.
        val kept = keep(copies + at(LocalDate(2026, 8, 1)))
        assertEquals(
            listOf(LocalDate(2026, 8, 1)) + (9 downTo 4).map { LocalDate(2026, 1, it) },
            kept.map { it.toLocalDateTime(ZONE).date },
        )
    }

    @Test
    fun onlyTheNewestOfADayStays() {
        val day = LocalDate(2026, 12, 22)
        val evening = day.atTime(LocalTime(23, 30)).toInstant(ZONE)
        // Half past midnight is the next day here, and still the same one in UTC.
        val afterMidnight = day.plus(DatePeriod(days = 1)).atTime(LocalTime(0, 30)).toInstant(ZONE)
        assertEquals(listOf(evening), keep(listOf(at(day), evening)))
        assertEquals(listOf(afterMidnight, evening), keep(listOf(evening, afterMidnight)))
        assertEquals(emptyList(), keep(emptyList()))
    }

    private fun keep(copies: List<Instant>) = copiesToKeep(copies, ZONE) { it }

    private fun at(day: LocalDate): Instant = day.atTime(LocalTime(8, 0)).toInstant(ZONE)

    private companion object {
        val ZONE = TimeZone.of("Europe/Berlin")
    }
}
