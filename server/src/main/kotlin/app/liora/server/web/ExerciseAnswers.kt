package app.liora.server.web

import app.liora.core.domain.ExerciseProgress
import app.liora.core.domain.HistoryRecords
import app.liora.core.domain.PersonalRecords
import app.liora.core.domain.RecordType
import app.liora.core.domain.Stalls
import app.liora.core.domain.sessionsByExercise
import app.liora.core.domain.tellingRepMaxes
import app.liora.core.model.Exercise
import app.liora.server.operations.Desk
import app.liora.server.store.ExercisePictures

/** Every exercise there is, the hidden ones too. */
internal suspend fun Desk.exercisesForWeb(): List<ExerciseInList> {
    val sessions = sessionsByExercise(workouts())
    return exercises()
        .search
        .search("", includeArchived = true)
        .map { exercise ->
            val done = sessions[exercise.id].orEmpty()
            ExerciseInList(
                id = exercise.id,
                name = exercise.name,
                picture = exercise.tile,
                primary = exercise.primaryMuscles.toList(),
                tracking = exercise.trackingType,
                equipment = exercise.equipment,
                own = exercise.isCustom,
                hidden = exercise.settings.archived,
                sessions = done.size,
                lastDone = done.lastOrNull()?.let { dayOf(it.startedAt).toString() },
            )
        }
}

/** The exercises that go by [text], in any language and with a typo or two, as the phone finds them. */
internal suspend fun Desk.foundForWeb(text: String): Found =
    Found(exercises().search.search(text, includeArchived = true).map { it.id })

/** The exercise with [id]: its curves, records and sessions; null when it isn't there (any more). */
internal suspend fun Desk.exerciseForWeb(id: String): ExercisePage? {
    val exercise = exercises()[id] ?: return null
    val settings = settings()
    val formula = settings.oneRepMaxFormula
    val tracking = exercise.trackingType
    val workouts = workouts().filter { workout -> workout.exercises.any { it.exerciseId == id } }
    val sessions = sessionsByExercise(workouts)[id].orEmpty()
    val broken = HistoryRecords.of(workouts, formula) { tracking }
    val best = PersonalRecords.compute(tracking, sessions.flatMap { it.sets }, formula).values
    return ExercisePage(
        id = id,
        name = exercise.name,
        tracking = tracking,
        equipment = exercise.equipment,
        primary = exercise.primaryMuscles.toList(),
        secondary = exercise.secondaryMuscles.toList(),
        pictures = exercise.pictures,
        howTo = exercise.instructions,
        note = exercise.settings.stickyNote,
        own = exercise.isCustom,
        hidden = exercise.settings.archived,
        rest = exercise.settings.restWorkingSeconds,
        warmupRest = exercise.settings.restWarmupSeconds,
        usualRest = settings.rest.working.inWholeSeconds,
        usualWarmupRest = settings.rest.warmup.inWholeSeconds,
        loadStep = exercise.settings.loadStep?.exact(),
        routines =
            routines()
                .filter { routine -> routine.exercises.any { it.exerciseId == id } }
                .map { RoutineNamed(it.id, it.name) },
        stalledWeeks = Stalls.of(tracking, sessions, now, settings.stallWindow, formula)?.weeks(now),
        metrics =
            ExerciseProgress
                .metricsFor(tracking)
                .map { Curve(it, shown(ExerciseProgress.series(tracking, sessions, it, formula))) }
                .filter { it.points.isNotEmpty() },
        records =
            best
                .filter { it.key.type != RecordType.RepMax }
                .sortedBy { it.key.type }
                .map { RecordHeld(it.key.type, it.value.exact(), dayOf(it.achievedAt).toString()) },
        repMaxes =
            best.tellingRepMaxes().map {
                RepMax(checkNotNull(it.key.reps), it.value.exact(), dayOf(it.achievedAt).toString())
            },
        sessions =
            sessions.reversed().map { session ->
                Session(
                    workoutId = session.workoutId,
                    workout = session.workoutName,
                    day = dayOf(session.startedAt).toString(),
                    sets = session.sets.map { it.shown() },
                    isRecord = session.sets.any { it.id in broken },
                )
            },
    )
}

/** Where its photos are for a page (WebRoutes.kt). */
internal val Exercise.pictures: List<String>
    get() = imageUrls.mapNotNull(ExercisePictures::pathOf).map { "/app/pictures/$it" }

/** Where its first photo is for a list of exercises. */
internal val Exercise.tile: String?
    get() = imageUrls.firstNotNullOfOrNull(ExercisePictures::pathOf)?.let { "/app/tiles/$it" }
