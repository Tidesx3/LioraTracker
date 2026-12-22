package app.liora.core.domain

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * Which dated copies to keep, newest first: the newest of each of the last 7 days, 4 weeks and 12 months that
 * have one, so a mistake noticed months later can still be undone. Days without a copy don't count, so a break
 * from training doesn't cost any. One copy can stand for a day, a week and a month at once; at most 23 stay.
 */
fun <T> copiesToKeep(
    copies: List<T>,
    zone: TimeZone,
    madeAt: (T) -> Instant,
): List<T> {
    val newestFirst = copies.sortedByDescending(madeAt)

    fun newestOfEach(
        count: Int,
        period: (LocalDate) -> LocalDate,
    ): List<T> = newestFirst.distinctBy { period(madeAt(it).toLocalDateTime(zone).date) }.take(count)

    val kept =
        newestOfEach(DAILY) { it } +
            // By its Monday, and by its first day: the same in every year a week or month runs into.
            newestOfEach(WEEKLY) { it.minus(it.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY) } +
            newestOfEach(MONTHLY) { LocalDate(it.year, it.month, 1) }
    return newestFirst.filter(kept.toSet()::contains)
}

private const val DAILY = 7
private const val WEEKLY = 4
private const val MONTHLY = 12
