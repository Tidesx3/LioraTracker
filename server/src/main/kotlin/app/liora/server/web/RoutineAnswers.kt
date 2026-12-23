package app.liora.server.web

import app.liora.core.domain.LastTime
import app.liora.core.domain.MuscleWork
import app.liora.core.domain.setsPerMuscle
import app.liora.core.model.Muscle
import app.liora.core.model.Routine
import app.liora.core.model.RoutineExercise
import app.liora.core.model.SetType
import app.liora.server.operations.Desk
import app.liora.server.operations.ExerciseBook
import app.liora.server.operations.turns
import kotlinx.coroutines.flow.first

/** The routines in their folders, and in a rotation the one whose turn it is. */
internal suspend fun Desk.routinesForWeb(): Routines {
    val book = exercises()
    val turns = turns(workouts()).associateBy { it.folderId }
    val lastDone = liora.history.lastDoneByRoutine.first()
    return Routines(
        folders = folders().map { FolderInList(it.id, it.name, it.rotation, turns[it.id]?.nextRoutineId) },
        routines =
            routines().map { routine ->
                RoutineInList(
                    id = routine.id,
                    name = routine.name,
                    folder = routine.folderId,
                    exercises = routine.exercises.map { book.nameOf(it.exerciseId) },
                    sets = routine.exercises.sumOf { it.workingSets },
                    lastDone = lastDone[routine.id]?.let(::dayOf)?.toString(),
                )
            },
    )
}

/** The routine with [id], as it's written down and as its next start will have it; null when it isn't there. */
internal suspend fun Desk.routineForWeb(id: String): RoutinePage? {
    val routine = routines().firstOrNull { it.id == id } ?: return null
    val all = workouts()
    val book = exercises()
    return RoutinePage(
        routine = routineDraft(routine, book),
        folder = folders().firstOrNull { it.id == routine.folderId }?.name,
        planned = planned(routine, all, book),
        notes = routine.exercises.map { book[it.exerciseId]?.settings?.stickyNote.orEmpty() },
        lastDone = lastDone(routine),
        times = all.count { it.routineId == id },
        muscles = routine.muscles(book),
    )
}

internal suspend fun Desk.lastDone(routine: Routine): String? =
    liora.history.lastDoneByRoutine
        .first()[routine.id]
        ?.let(::dayOf)
        ?.toString()

private val RoutineExercise.workingSets: Int get() = sets.count { it.type != SetType.Warmup }

private fun Routine.muscles(book: ExerciseBook): Map<Muscle, Double> =
    setsPerMuscle(
        exercises.mapNotNull { exercise ->
            book[exercise.exerciseId]?.let { MuscleWork(it.primaryMuscles, it.secondaryMuscles, exercise.workingSets) }
        },
    ).shown()

/** "Last time" is the same routine's, unless Settings say wherever it was. */
internal suspend fun Desk.scopeOf(routine: Routine): String? =
    routine.id.takeIf { settings().progression.lastTime == LastTime.SameRoutine }
