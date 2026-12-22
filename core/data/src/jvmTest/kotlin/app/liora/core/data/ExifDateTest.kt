package app.liora.core.data

import app.liora.core.data.body.exifDateTaken
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class ExifDateTest {
    private val vienna = TimeZone.of("Europe/Vienna")

    @Test
    fun datesUseTheirOffsetOrElseTheZoneHere() {
        val taken = "2026:08:01 07:45:00"
        assertEquals(Instant.parse("2026-08-01T04:45:00Z"), exifDateTaken(taken, "+03:00", vienna))
        assertEquals(Instant.parse("2026-08-01T05:45:00Z"), exifDateTaken(taken, null, vienna))
    }

    @Test
    fun camerasWithoutASetClockAndJunkHaveNoDate() {
        assertNull(exifDateTaken("0000:00:00 00:00:00", null, vienna))
        assertNull(exifDateTaken("yesterday", null, vienna))
        assertNull(exifDateTaken(null, null, vienna))
    }
}
