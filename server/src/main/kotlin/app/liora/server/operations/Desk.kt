package app.liora.server.operations

import app.liora.core.data.backup.CopyPart
import app.liora.core.domain.ExerciseSearch
import app.liora.core.domain.Settings
import app.liora.core.domain.TrainingCalendar
import app.liora.core.domain.importing.ExerciseChoice
import app.liora.core.domain.importing.ExerciseMatcher
import app.liora.core.domain.importing.SetFields
import app.liora.core.model.Exercise
import app.liora.core.model.FinishedWorkout
import app.liora.core.model.GymProfile
import app.liora.core.model.Routine
import app.liora.core.model.RoutineFolder
import app.liora.core.model.TrackingType
import app.liora.server.LioraServer
import app.liora.server.access.AccessEntity
import app.liora.server.access.AccessKind
import app.liora.server.agents.Changer
import app.liora.server.liora.ServerLiora
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import java.util.Locale
import kotlin.time.Instant

/**
 * What an operation or a page works on: the training here, for the [agent] or browser that asked, in the language of
 * [locale]. Everything is read as it is now.
 */
@Suppress("TooManyFunctions") // one per thing operations look up
internal class Desk(
    val server: LioraServer,
    val agent: AccessEntity,
    /** For an agent, where it was let in from, as far as that's known. */
    val locale: Locale? = agent.language?.let(Locale::forLanguageTag),
) {
    val liora: ServerLiora get() = server.liora
    val zone: TimeZone = server.zone()
    val now: Instant = server.clock.now()
    val today: LocalDate get() = dayOf(now)

    /** Who changes something here, as the log names them. */
    val changer: Changer get() = if (agent.kind == AccessKind.Browser) Changer.ThePage else Changer(agent)

    /** What exercises are called in the answer. */
    val language: String get() = locale?.language ?: "en"

    suspend fun settings(): Settings = liora.settings.current()

    suspend fun measures() = Measures(settings().units)

    suspend fun exercises() = ExerciseBook(liora.exercises.observeExercises(language).first())

    /** Every finished workout, newest first. */
    suspend fun workouts(): List<FinishedWorkout> = liora.history.workouts.first()

    suspend fun routines(): List<Routine> = liora.routines.routines.first()

    suspend fun folders(): List<RoutineFolder> = liora.routines.folders.first()

    suspend fun gyms(): List<GymProfile> = liora.gyms.profiles.first()

    fun dayOf(instant: Instant): LocalDate = TrainingCalendar.dayOf(instant, zone)

    /** A moment as people here read a clock: 2026-12-21T18:05. */
    fun clockTime(instant: Instant): String = instant.toLocalDateTime(zone).let { "${it.date}T${it.time.toShort()}" }

    /** A moment written as [text]: a day and time here, or with its own offset from UTC. */
    fun moment(
        text: String,
        field: String,
    ): Instant {
        val written = text.trim().replace(' ', 'T')
        return Instant.parseOrNull(written)
            ?: LocalDateTime.Formats.ISO
                .parseOrNull(written)
                ?.toInstant(zone)
            ?: cantDo("$field: “$text” isn’t a day and time. Write it like ${clockTime(now)}, in $zone.")
    }

    fun day(
        text: String,
        field: String,
    ): LocalDate =
        LocalDate.Formats.ISO.parseOrNull(text.trim())
            ?: cantDo("$field: “$text” isn’t a day. Write it like $today.")

    fun startOf(day: LocalDate): Instant = day.atTime(LocalTime(0, 0)).toInstant(zone)

    private fun LocalTime.toShort() = "${hour.twoDigits()}:${minute.twoDigits()}"

    private fun Int.twoDigits() = toString().padStart(2, '0')
}

/** The exercises here, built-in and the user's own, by id or by any of their names. */
internal class ExerciseBook(
    val all: List<Exercise>,
) {
    private val byId = all.associateBy { it.id }
    private val matcher by lazy { ExerciseMatcher(all) }
    val search by lazy { ExerciseSearch(all) }

    operator fun get(id: String): Exercise? = byId[id]

    fun nameOf(id: String): String = byId[id]?.name ?: "an exercise that’s gone ($id)"

    fun trackingOf(id: String): TrackingType = byId[id]?.trackingType ?: TrackingType.WeightReps

    /** The exercise meant by [reference], its id or a name; what it's most like is named when there's none. */
    fun find(
        reference: String,
        field: String = "exercise",
    ): Exercise {
        findOrNull(reference)?.let { return it }
        val close = search.search(reference).take(CLOSE).ifEmpty { listOfNotNull(closest(reference)) }
        val hint =
            if (close.isEmpty()) {
                "Look for it with search_exercises."
            } else {
                "Did you mean ${close.joinToString(" or ") { "“${it.name}” (${it.id})" }}?"
            }
        cantDo("$field: there’s no exercise “$reference”. $hint create_exercise makes a new one.", Refusal.Gone)
    }

    fun findOrNull(reference: String): Exercise? =
        byId[reference.trim()]
            ?: all.firstOrNull { it.name.equals(reference.trim(), ignoreCase = true) }
            ?: (
                matcher
                    .suggest(
                        reference,
                        SetFields.None,
                    ).choice as? ExerciseChoice.Existing
            )?.let { byId[it.exerciseId] }

    private fun closest(reference: String): Exercise? =
        matcher.suggest(reference, SetFields.None).closest?.let { byId[it] }

    private companion object {
        const val CLOSE = 3
    }
}

/** The one of [these] meant by [reference], its id or its name. */
internal fun <T> pick(
    these: List<T>,
    reference: String,
    what: String,
    id: (T) -> String,
    name: (T) -> String?,
): T {
    these.firstOrNull { id(it) == reference.trim() }?.let { return it }
    val named = these.filter { name(it)?.trim().equals(reference.trim(), ignoreCase = true) }
    return when (named.size) {
        1 -> {
            named.single()
        }

        0 -> {
            val names = these.take(MOST_NAMED).joinToString { "“${name(it) ?: id(it)}”" }
            cantDo(
                "There’s no $what “$reference”. " + if (names.isEmpty()) "There are none yet." else "There’s $names.",
                Refusal.Gone,
            )
        }

        else -> {
            cantDo("${named.size} ${what}s are called “$reference”. Use an id: ${named.joinToString { id(it) }}.")
        }
    }
}

internal suspend fun Desk.routine(reference: String): Routine =
    pick(routines(), reference, "routine", { it.id }, { it.name })

internal suspend fun Desk.folder(reference: String): RoutineFolder =
    pick(folders(), reference, "folder", { it.id }, { it.name })

internal suspend fun Desk.gym(reference: String): GymProfile = pick(gyms(), reference, "gym", { it.id }, { it.name })

/** A workout by its id: several can share a name, and a day. */
internal suspend fun Desk.workout(id: String): FinishedWorkout =
    workouts().firstOrNull { it.id == id.trim() }
        ?: cantDo("There’s no workout with the id “$id”. list_workouts gives the ids.", Refusal.Gone)

/** What a part is called to agents. */
internal val CopyPart.word: String
    get() =
        when (this) {
            CopyPart.Exercises -> "exercise"
            CopyPart.Folders -> "folder"
            CopyPart.Routines -> "routine"
            CopyPart.Workouts -> "workout"
            CopyPart.Measurements -> "measurement"
            CopyPart.Photos -> "photo"
            CopyPart.Gyms -> "gym"
            CopyPart.Settings -> "settings"
        }

private const val MOST_NAMED = 30
