package app.liora.core.data.body

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.toInstant
import kotlin.time.Instant

/**
 * When the camera says it took the photo: EXIF's `2026:08:01 08:00:00`, in the offset it recorded or,
 * as most cameras leave that out, in [zone]. Null when there's no readable date.
 */
fun exifDateTaken(
    dateTime: String?,
    offset: String?,
    zone: TimeZone,
): Instant? {
    val local = dateTime?.trim()?.let(::parseExifDateTime) ?: return null
    val recorded = offset?.trim()?.let { runCatching { UtcOffset.parse(it) }.getOrNull() }
    return if (recorded != null) local.toInstant(recorded) else local.toInstant(zone)
}

/** `2026:08:01 08:00:00`; null for anything else, such as the zeros a camera without a set clock writes. */
private fun parseExifDateTime(text: String): LocalDateTime? {
    if (!EXIF_DATE_TIME.matches(text)) return null
    // The date's colons become dashes, and the space a T: ISO 8601.
    val iso = text.replaceFirst(':', '-').replaceFirst(':', '-').replace(' ', 'T')
    return runCatching { LocalDateTime.parse(iso) }.getOrNull()
}

private val EXIF_DATE_TIME = Regex("""\d{4}:\d{2}:\d{2} \d{2}:\d{2}:\d{2}""")
