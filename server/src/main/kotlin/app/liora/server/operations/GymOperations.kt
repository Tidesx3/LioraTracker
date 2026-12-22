package app.liora.server.operations

import app.liora.core.domain.GymProfiles
import app.liora.core.model.DumbbellRun
import app.liora.core.model.GymProfile
import app.liora.core.model.Mass
import app.liora.core.model.PlatePairs
import app.liora.core.model.WeightUnit
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/** A gym in the numbers its equipment is labelled with. */
@Serializable
internal class GymShown(
    val id: String,
    val name: String,
    val unit: UnitOfWeight,
    val barbell: Amount,
    val ezBar: Amount,
    val plates: List<PlatesShown>,
    val dumbbells: List<DumbbellsShown>,
    val stackStep: Amount,
    /** What weights suggested and checked here round to. A phone’s own choice is its own. */
    val usedHere: Boolean,
)

@Serializable
internal class PlatesShown(
    val weight: Amount,
    val pairs: Int,
)

@Serializable
internal class DumbbellsShown(
    val from: Amount,
    val to: Amount,
    val step: Amount,
)

@Serializable
internal class PlatesInput(
    @Doc("What one plate weighs, in the gym’s unit") val weight: Double,
    @Doc("How many pairs of it go on one bar") val pairs: Int,
)

@Serializable
internal class DumbbellsInput(
    @Doc("The lightest of the run, in the gym’s unit") val from: Double,
    @Doc("The heaviest") val to: Double,
    @Doc("From one to the next") val step: Double,
)

@Serializable
internal class SaveGymInput(
    @Doc("The gym to change, by name or id. Left out, a new one is made, with what gyms usually have unless given")
    val gym: String? = null,
    @Doc("Its name; needed for a new one") val name: String? = null,
    @Doc("What its weights are labelled in, kg or lb. Changing it starts over with the usual equipment in that unit")
    val unit: UnitOfWeight? = null,
    @Doc("What its barbell weighs") val barbell: Double? = null,
    @Doc("What its EZ bar weighs") val ezBar: Double? = null,
    @Doc("All its plates") val plates: List<PlatesInput>? = null,
    @Doc("All its dumbbells, in runs of equal steps, such as 2 to 40 by 2 and 42.5 to 50 by 2.5")
    val dumbbells: List<DumbbellsInput>? = null,
    @Doc("What one step of its machines and cables adds") val stackStep: Double? = null,
    @Doc(
        "true: weights suggested and checked here round to this gym from now on. Which gym the phone is at is chosen " +
            "on the phone",
    )
    val useHere: Boolean = false,
)

@Serializable
internal class GymRef(
    @Doc("The gym, by name or id") val gym: String,
)

internal fun GymProfile.shown(used: Boolean): GymShown {
    val inUnit = { mass: Mass -> mass.inUnit(unit).rounded(GYM_DIGITS) }
    return GymShown(
        id = id,
        name = name,
        unit = unit,
        barbell = inUnit(barbell),
        ezBar = inUnit(ezBar),
        plates = plates.map { PlatesShown(inUnit(it.weight), it.pairs) },
        dumbbells = dumbbells.map { DumbbellsShown(inUnit(it.from), inUnit(it.to), inUnit(it.step)) },
        stackStep = inUnit(stackStep),
        usedHere = used,
    )
}

internal val saveGym =
    changes<SaveGymInput, GymShown>(
        name = "save_gym",
        title = "Set up or change a gym",
        description =
            "Sets up a gym, or changes one: its bars, plates, dumbbells and stack steps, all in its own unit. " +
                "Weights round to what a gym can load.",
    ) { input ->
        val old = input.gym?.let { gym(it) }
        if (old == null && input.name == null) cantDo("name: a new gym needs one")
        val unit = input.unit ?: old?.unit ?: settings().units.weight
        val base = old?.takeIf { it.unit == unit } ?: GymProfiles.standard(unit)
        val gym =
            input.equipment(base, unit).copy(
                id = old?.id.orEmpty(),
                name = input.name?.let { named(it, "name") } ?: checkNotNull(old).name,
            )
        val inUse =
            liora.gyms.active
                .first()
                .id
        val id = liora.gyms.save(gym)
        // A phone goes on with the gym just set up on it; an agent setting one up says nothing about where anyone is.
        when {
            input.useHere -> liora.gyms.use(id)
            inUse != GymProfiles.STANDARD_ID -> liora.gyms.use(inUse)
        }
        gym(id).shown(
            used =
                liora.gyms.active
                    .first()
                    .id == id,
        )
    }

/** What the gym has: as in [base], with what's given in its place. */
private fun SaveGymInput.equipment(
    base: GymProfile,
    unit: WeightUnit,
): GymProfile {
    val mass = { value: Double, field: String ->
        if (value <= 0 || value > MOST) cantDo("$field: $value can’t be right in ${unit.symbol}")
        Mass.of(value, unit)
    }
    return base.copy(
        unit = unit,
        barbell = barbell?.let { mass(it, "barbell") } ?: base.barbell,
        ezBar = ezBar?.let { mass(it, "ezBar") } ?: base.ezBar,
        stackStep = stackStep?.let { mass(it, "stackStep") } ?: base.stackStep,
        plates =
            plates
                ?.mapIndexed { index, plate ->
                    if (plate.pairs !in 1..MOST_PAIRS) cantDo("plates[${index + 1}].pairs: from 1 to $MOST_PAIRS")
                    PlatePairs(mass(plate.weight, "plates[${index + 1}].weight"), plate.pairs)
                }?.sortedByDescending { it.weight }
                ?: base.plates,
        dumbbells =
            dumbbells?.mapIndexed { index, run ->
                val at = "dumbbells[${index + 1}]"
                if (run.to < run.from) cantDo("$at.to: it has to be from ${plain(run.from)} up")
                DumbbellRun(mass(run.from, "$at.from"), mass(run.to, "$at.to"), mass(run.step, "$at.step"))
            } ?: base.dumbbells,
    )
}

internal val deleteGym =
    deletes<GymRef, Unit>(
        name = "delete_gym",
        title = "Delete a gym",
        description = "Removes a gym. What was trained there stays.",
    ) { input -> liora.gyms.delete(gym(input.gym).id) }

private const val GYM_DIGITS = 3
private const val MOST = 1_000.0
private const val MOST_PAIRS = 50
