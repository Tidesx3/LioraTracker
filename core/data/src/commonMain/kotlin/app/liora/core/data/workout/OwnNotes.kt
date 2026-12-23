package app.liora.core.data.workout

import app.liora.core.database.dao.ExerciseDao
import app.liora.core.model.WorkoutExercise

/** The own notes of a workout's exercises, by exercise id: what shows with those no routine has. */
internal suspend fun ExerciseDao.ownNotesOf(exercises: List<WorkoutExercise>): Map<String, String?> =
    exercises.map { it.exerciseId }.distinct().associateWith { settingsOf(it).stickyNote }
