package app.liora.server.http

import java.text.NumberFormat
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.time.Instant
import kotlin.time.toJavaInstant

// The server's own time zone, which its nights are counted in too.
internal fun Texts.day(at: Instant): String =
    DateTimeFormatter
        .ofLocalizedDate(FormatStyle.MEDIUM)
        .withLocale(locale)
        .format(at.toJavaInstant().atZone(ZoneId.systemDefault()))

internal fun Texts.moment(at: Instant): String =
    DateTimeFormatter
        .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(locale)
        .format(at.toJavaInstant().atZone(ZoneId.systemDefault()))

internal fun Texts.size(bytes: Long): String {
    val numbers = NumberFormat.getInstance(locale).apply { maximumFractionDigits = 1 }
    return if (bytes < MEGABYTE) {
        "${numbers.format(maxOf(1, bytes / KILOBYTE))} KB"
    } else {
        "${numbers.format(bytes.toDouble() / MEGABYTE)} MB"
    }
}

private const val KILOBYTE = 1_000L
private const val MEGABYTE = 1_000_000L
