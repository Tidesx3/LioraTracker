package app.liora.server.web

import app.liora.core.data.sync.SyncProblem
import app.liora.core.domain.BodyMeasurements
import app.liora.core.domain.ProgressPoint
import app.liora.core.model.FinishedWorkout
import app.liora.core.model.LoggedSet
import app.liora.core.model.Mass
import app.liora.core.model.MeasurementType
import app.liora.core.model.Muscle
import app.liora.core.model.SyncStore
import app.liora.server.operations.Desk
import app.liora.server.operations.firstDayOfWeek
import app.liora.server.operations.rounded
import kotlinx.coroutines.flow.first
import kotlinx.datetime.isoDayNumber
import kotlin.time.Instant

internal suspend fun Desk.statusForWeb(): Status {
    val units = settings().units
    val sync = liora.sync.state(SyncStore.HomeServer).first()
    val phone =
        server.access.devices
            .first()
            .maxByOrNull { it.lastSeenAt }
    return Status(
        now = clockTime(now),
        units = UnitsShown(units.weight, units.bodyLength, units.distance),
        weekStartsOn = firstDayOfWeek().isoDayNumber,
        phone = phone?.let { PhoneSeen(it.name, clockTime(Instant.fromEpochMilliseconds(it.lastSeenAt))) },
        needsYou = server.backups.failed || sync.problem == SyncProblem.NewerApp,
        // Whatever changes here, a phone or an agent did it, and the server's own copy catches up with it by a sync.
        state = "$today ${sync.lastSynced?.toEpochMilliseconds() ?: 0}",
    )
}

/** Everything that was measured, and the photos. */
internal suspend fun Desk.bodyForWeb(): Body {
    val all = liora.body.measurements.first()
    val weights = BodyMeasurements.daily(all, MeasurementType.Bodyweight, zone)
    return Body(
        measurements =
            MeasurementType.entries.mapNotNull { type ->
                BodyMeasurements
                    .daily(all, type, zone)
                    .map { DayValue(it.day.toString(), it.value.exact()) }
                    .takeIf { it.isNotEmpty() }
                    ?.let { MeasuredDays(type, it) }
            },
        photos =
            liora.photos.photos.first().map { photo ->
                val day = dayOf(photo.takenAt)
                Photo(photo.id, day.toString(), photo.pose, BodyMeasurements.around(weights, day)?.value?.exact())
            },
    )
}

/** A stored value without the crumbs that adding up leaves: to the hundredth of a gram, or of a millimetre. */
internal fun Double.exact(): Double = rounded(EXACT_DIGITS)

internal fun Mass.exact(): Double = kilograms.exact()

internal fun LoggedSet.shown() =
    SetDone(
        type = type,
        weight = weight?.exact(),
        reps = reps,
        seconds = duration?.inWholeSeconds,
        meters = distanceMeters?.exact(),
        rpe = rpe,
    )

/** The working sets each muscle got, as the app counts them; the ones it got none of aren't in it. */
internal fun Map<Muscle, Double>.shown(): Map<Muscle, Double> = toSortedMap()

internal fun Desk.shown(points: List<ProgressPoint>): List<DayValue> =
    points.map { DayValue(dayOf(it.at).toString(), it.value.exact()) }

/** As the app says how long a workout took: one of seconds still took a minute. */
internal val FinishedWorkout.minutes: Long get() = duration.inWholeMinutes.coerceAtLeast(1)

private const val EXACT_DIGITS = 5
