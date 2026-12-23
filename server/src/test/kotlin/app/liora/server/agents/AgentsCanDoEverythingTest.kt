package app.liora.server.agents

import app.liora.core.data.backup.BackupRepository
import app.liora.core.data.backup.CopyRepository
import app.liora.core.data.body.BodyRepository
import app.liora.core.data.body.ProgressPhotoRepository
import app.liora.core.data.exercise.ExerciseRepository
import app.liora.core.data.gym.GymProfileRepository
import app.liora.core.data.health.HealthRepository
import app.liora.core.data.importing.ImportRepository
import app.liora.core.data.importing.RoutineImportRepository
import app.liora.core.data.progression.ProgressionRepository
import app.liora.core.data.routine.RotationRepository
import app.liora.core.data.routine.RoutineRepository
import app.liora.core.data.settings.SettingsRepository
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.update.UpdateRepository
import app.liora.core.data.walkthrough.WalkthroughRepository
import app.liora.core.data.workout.ActiveWorkoutRepository
import app.liora.core.data.workout.FinishedWorkoutSession
import app.liora.core.data.workout.RestTimerRepository
import app.liora.core.data.workout.SetLogger
import app.liora.core.data.workout.WeekProgressRepository
import app.liora.core.data.workout.WorkoutEditor
import app.liora.core.data.workout.WorkoutHistoryRepository
import app.liora.core.data.workout.WorkoutSession
import app.liora.core.domain.Settings
import app.liora.server.operations.Effect
import app.liora.server.operations.Operations
import kotlinx.coroutines.flow.first
import java.lang.reflect.Modifier
import java.nio.file.Path
import java.util.jar.JarFile
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * An agent can change everything its user can. The app's screens change things only through these repositories, so
 * each of their functions is listed here with the tool that does the same. A new one fails this until it has a tool,
 * or a reason why not.
 */
class AgentsCanDoEverythingTest {
    private sealed interface Way {
        /** The tool that does it. */
        data class Tool(
            val name: String,
        ) : Way

        /** It changes nothing the user would know. */
        data object Reads : Way

        data class NotForAgents(
            val why: String,
        ) : Way
    }

    private fun by(tool: String) = Way.Tool(tool)

    private val everything: Map<KClass<*>, Map<String, Way>> =
        mapOf(
            RoutineRepository::class to
                mapOf(
                    "getRoutines" to Way.Reads,
                    "getFolders" to Way.Reads,
                    "observeRoutine" to Way.Reads,
                    "get" to Way.Reads,
                    "save" to by("save_routines"),
                    "setExerciseNote" to by("edit_routine"),
                    "duplicate" to by("copy_routine"),
                    "delete" to by("delete_routine"),
                    "moveToFolder" to by("edit_routine"),
                    "setOrder" to by("arrange_routines"),
                    "createFolder" to by("save_folder"),
                    "renameFolder" to by("save_folder"),
                    "setRotation" to by("save_folder"),
                    "setFolderOrder" to by("arrange_routines"),
                    "deleteFolder" to by("delete_folder"),
                ),
            ExerciseRepository::class to
                mapOf(
                    "observeExercises" to Way.Reads,
                    "observeExercise" to Way.Reads,
                    "isInUse" to Way.Reads,
                    "hasLoggedSets" to Way.Reads,
                    "createCustom" to by("create_exercise"),
                    "updateCustom" to by("edit_exercise"),
                    "setNote" to by("edit_exercise"),
                    "setLoadStep" to by("edit_exercise"),
                    "setRests" to by("edit_exercise"),
                    "setArchived" to by("edit_exercise"),
                    "deleteCustom" to by("delete_exercise"),
                ),
            WorkoutHistoryRepository::class to
                mapOf(
                    "getWorkouts" to Way.Reads,
                    "getTrainingStarts" to Way.Reads,
                    "getLastDoneByRoutine" to Way.Reads,
                    "sessionsOf" to Way.Reads,
                    "edit" to by("edit_workout"),
                    "save" to by("log_workout"),
                    "delete" to by("delete_workout"),
                    "saveAsRoutine" to by("save_workout_as_routine"),
                ),
            FinishedWorkoutSession::class to
                mapOf(
                    "getWorkout" to Way.Reads,
                    "setTimes" to by("edit_workout"),
                    "tidyUp" to Way.NotForAgents("sets left open are the logger's, and agents leave none"),
                ),
            WorkoutSession::class to
                mapOf(
                    "getPreviousSets" to Way.Reads,
                    "getExerciseHistory" to Way.Reads,
                    "getEditor" to Way.Reads,
                    "getSets" to Way.Reads,
                    "rename" to by("edit_workout"),
                ),
            WorkoutEditor::class to
                listOf(
                    "addExercises",
                    "replaceExercise",
                    "removeExercise",
                    "reorder",
                    "linkWithNext",
                    "unlink",
                    "setRest",
                    "setNotes",
                ).associateWith { by("edit_workout") },
            SetLogger::class to
                listOf("addSet", "addWarmups", "updateSet", "removeSet").associateWith { by("edit_workout") } +
                listOf("completeSet", "completeCurrentSet", "reopenSet").associateWith {
                    Way.NotForAgents("ticking off is for a workout in progress, which only the phone has")
                },
            BodyRepository::class to
                mapOf(
                    "getMeasurements" to Way.Reads,
                    "saveDay" to by("save_body_measurements"),
                    "addMissing" to Way.NotForAgents("it takes in what Health Connect read on the phone"),
                ),
            ProgressPhotoRepository::class to
                mapOf(
                    "getPhotos" to Way.Reads,
                    "add" to by("save_photo"),
                    "setPose" to by("save_photo"),
                    "moveTo" to by("save_photo"),
                    "delete" to by("delete_photo"),
                ),
            GymProfileRepository::class to
                mapOf(
                    "getProfiles" to Way.Reads,
                    "getActive" to Way.Reads,
                    "get" to Way.Reads,
                    "save" to by("save_gym"),
                    "delete" to by("delete_gym"),
                    "use" to
                        Way.NotForAgents("which gym a phone is at is chosen on the phone; the server's own is useHere"),
                ),
            SettingsRepository::class to
                mapOf(
                    "getSettings" to Way.Reads,
                    "current" to Way.Reads,
                    "update" to by("update_settings"),
                ),
            WeekProgressRepository::class to mapOf("progress" to Way.Reads, "setGoal" to by("update_settings")),
            ImportRepository::class to
                mapOf("read" to Way.Reads, "withWeightUnit" to Way.Reads, "import" to by("import_csv")),
            RoutineImportRepository::class to
                mapOf("readFile" to Way.Reads, "read" to Way.Reads, "import" to by("save_routines")),
        )

    /** Repositories that change nothing an agent should, and why. */
    private val others: Map<KClass<*>, String> =
        mapOf(
            ActiveWorkoutRepository::class to "the workout in progress is on the phone alone",
            RestTimerRepository::class to "a running rest belongs to the workout in progress",
            RotationRepository::class to "it only reads whose turn it is",
            ProgressionRepository::class to "it only works out targets",
            CopyRepository::class to "go_back_to_copy does it with the server's own copies, and undo_change undoes it",
            BackupRepository::class to "it reads and writes files on the phone",
            SyncRepository::class to "which stores a phone syncs with is the phone's",
            HealthRepository::class to "Health Connect is on the phone",
            UpdateRepository::class to "the app updates itself",
            WalkthroughRepository::class to "it's about the first launch on a phone",
        )

    @Test
    fun noRepositoryIsLeftOut() {
        val code =
            Path.of(
                RoutineRepository::class.java.protectionDomain.codeSource.location
                    .toURI(),
            )
        val names =
            JarFile(code.toFile()).use { jar ->
                jar.entries().toList().map { it.name }.filter {
                    it.startsWith("app/liora/") &&
                        it.endsWith("Repository.class")
                }
            }
        val repositories =
            names
                .map {
                    Class.forName(
                        it.removeSuffix(".class").replace('/', '.'),
                    )
                }.filter { it.isInterface }
                .map { it.simpleName }
        val known = (everything.keys + others.keys).mapNotNull { it.simpleName }.filter { it.endsWith("Repository") }
        assertEquals(repositories.sorted(), known.sorted())
    }

    @Test
    fun everyChangeTheAppMakesHasATool() {
        for ((repository, ways) in everything) {
            val functions =
                repository.java.declaredMethods
                    .filter { !it.isSynthetic && !Modifier.isStatic(it.modifiers) }
                    // Functions that take a Mass have a hash after their name.
                    .map { it.name.substringBefore('-') }
                    .toSet()
            assertEquals(functions.sorted(), ways.keys.sorted(), "What ${repository.simpleName} does")
        }
    }

    @Test
    fun theToolsAreThere() {
        val tools = everything.values.flatMap { it.values }.filterIsInstance<Way.Tool>()
        for (tool in tools) {
            assertTrue(
                checkNotNull(Operations[tool.name]) { tool.name }.effect != Effect.Reads,
                tool.name,
            )
        }
    }

    @Test
    fun everySettingCanBeChanged() =
        withAgent(training = false) { agent, server ->
            agent.call(
                "update_settings",
                """
                {
                  "weightUnit": "lb", "distanceUnit": "mi", "bodyLengthUnit": "in", "weeklyGoal": 4,
                  "rest": "2:45", "warmupRest": 30, "restSound": "marimba", "rpe": true, "raceLastTime": false,
                  "keepScreenOn": false, "oneRepMaxFormula": "brzycki", "stallWeeks": 6, "jumpLimitPercent": 20,
                  "repAims": "every_set", "stepUp": "first_set_at_top", "stepDown": "never", "lastTime": "anywhere",
                  "theme": "dark", "dynamicColor": true, "liquidGlass": false
                }
                """,
            )
            val before = leaves(Settings())
            val after =
                leaves(
                    server.liora.settings.settings
                        .first(),
                )
            assertEquals(emptyList(), before.keys.filter { before[it] == after[it] }, "Settings no tool changes")
        }

    /** Every single value in [settings], by where it is. */
    private fun leaves(
        settings: Any,
        at: String = "",
    ): Map<String, Any?> =
        settings.javaClass.declaredFields
            .filter { !Modifier.isStatic(it.modifiers) }
            .flatMap { field ->
                val value = field.apply { isAccessible = true }[settings]
                val name = at + field.name
                val isGroup = value != null && value !is Enum<*> && value.javaClass.name.startsWith("app.liora")
                if (isGroup) leaves(value, "$name.").toList() else listOf(name to value)
            }.toMap()
}
