package app.liora.server.operations

import app.liora.core.domain.LoadRounding
import app.liora.core.domain.Progression
import app.liora.core.model.Equipment
import app.liora.core.model.Exercise
import app.liora.core.model.FinishedWorkout
import app.liora.core.model.GymProfile
import app.liora.core.model.Mass
import app.liora.core.model.SetType
import app.liora.core.model.TrackingType
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/**
 * What's odd about the weights in [entries]: ones the gym can't load, and ones far above the heaviest of the weeks
 * [before]. They go in as asked all the same; null when there's nothing odd.
 */
internal suspend fun Desk.weightWarnings(
    entries: List<Entry>,
    before: Instant = now,
): List<String>? {
    val book = exercises()
    val check =
        WeightCheck(
            measures = measures(),
            gym = liora.gyms.active.first(),
            gymIsSetUp = gyms().isNotEmpty(),
            lately = workouts().filter { it.startedAt < before && it.startedAt >= before - LATELY },
            limitPercent = settings().jumpLimitPercent,
        )
    return entries
        .flatMap { entry -> book[entry.exerciseId]?.let { check.warnings(entry, it) }.orEmpty() }
        .distinct()
        .ifEmpty { null }
}

private class WeightCheck(
    private val measures: Measures,
    private val gym: GymProfile,
    private val gymIsSetUp: Boolean,
    private val lately: List<FinishedWorkout>,
    private val limitPercent: Int,
) {
    fun warnings(
        entry: Entry,
        exercise: Exercise,
    ): List<String> {
        val weights = entry.sets.filter { it.type != SetType.Warmup }.mapNotNull { it.weight }
        val heaviest = weights.maxOrNull() ?: return emptyList()
        return listOfNotNull(
            weights.firstOrNull { !loads(it, exercise) }?.let { cantLoad(it, exercise) },
            tooFar(heaviest, exercise),
        )
    }

    /** Whether the gym can make up [weight]. A stack's steps are only known once a gym is set up. */
    private fun loads(
        weight: Mass,
        exercise: Exercise,
    ): Boolean {
        val known =
            when (exercise.equipment) {
                Equipment.Barbell, Equipment.EzBar, Equipment.Dumbbell -> true
                Equipment.Machine, Equipment.Cable -> gymIsSetUp && exercise.settings.loadStep == null
                else -> false
            }
        if (!known) return true
        val loaded = LoadRounding.roundDown(weight, exercise.equipment, gym)
        return loaded != null && abs(loaded.kilograms - weight.kilograms) < TOLERANCE_KG
    }

    private fun cantLoad(
        weight: Mass,
        exercise: Exercise,
    ): String {
        val below = LoadRounding.roundDown(weight, exercise.equipment, gym)
        val above = LoadRounding.step(below ?: Mass.Zero, up = true, exercise.equipment, gym)
        val near = listOfNotNull(below, above).distinct().joinToString(" or ", transform = measures::weightText)
        val where = gym.name.ifBlank { null }?.let { "“$it”" } ?: "a usual gym"
        return "${exercise.name}: ${measures.weightText(weight)} can’t be loaded in $where; $near can."
    }

    private fun tooFar(
        weight: Mass,
        exercise: Exercise,
    ): String? {
        // Assistance is easier the more there is of it.
        val isHelp = exercise.trackingType == TrackingType.AssistedBodyweight
        val heaviest = heaviest(lately, exercise.id)?.takeUnless { isHelp } ?: return null
        val oneStepUp = LoadRounding.step(heaviest, up = true, exercise.equipment, gym)
        if (!Progression.isBigJump(weight, heaviest, oneStepUp, limitPercent)) return null
        val percent = ((weight.kilograms / heaviest.kilograms - 1) * PERCENT).roundToInt()
        return "${exercise.name}: ${measures.weightText(weight)} is $percent % above the heaviest of the six weeks " +
            "before (${measures.weightText(heaviest)}). Make sure that’s meant."
    }

    private companion object {
        const val TOLERANCE_KG = 0.05
        const val PERCENT = 100
    }
}

/** The heaviest working set of an exercise in [workouts]. */
internal fun heaviest(
    workouts: List<FinishedWorkout>,
    exerciseId: String,
): Mass? =
    workouts
        .flatMap { it.exercises }
        .filter { it.exerciseId == exerciseId }
        .flatMap { it.sets }
        .filter { it.isWorkingSet }
        .mapNotNull { it.weight }
        .maxOrNull()

/** How far back "lately" goes, as for progression. */
internal val LATELY = 42.days
