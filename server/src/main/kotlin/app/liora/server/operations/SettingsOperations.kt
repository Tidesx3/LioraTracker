package app.liora.server.operations

import app.liora.core.domain.BelowRange
import app.liora.core.domain.LastTime
import app.liora.core.domain.OneRepMaxFormula
import app.liora.core.domain.ProgressionSettings
import app.liora.core.domain.RepAims
import app.liora.core.domain.RestDefaults
import app.liora.core.domain.RestSound
import app.liora.core.domain.Settings
import app.liora.core.domain.StepUpWhen
import app.liora.core.domain.ThemeMode
import app.liora.core.domain.WeeklyGoals
import app.liora.core.model.DistanceUnit
import app.liora.core.model.LengthUnit
import app.liora.core.model.Units
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds

/** What Settings hold, to read and to change alike: what's left out of a change stays. */
@Serializable
internal class SettingsFields(
    @Doc("kg or lb: what weights are shown and typed in, here too") val weightUnit: UnitOfWeight? = null,
    @Doc("km (with metres) or mi (with yards)") val distanceUnit: UnitOfDistance? = null,
    @Doc("cm or in, for waist, arms and so on") val bodyLengthUnit: UnitOfBody? = null,
    @Doc("Training days a week to aim for, 1 to 7, from this week on. The streak counts weeks that reach it")
    val weeklyGoal: Int? = null,
    @Doc("Rest after a working set when neither routine nor exercise say, in seconds or as \"2:30\"; 0 is off")
    val rest: Written? = null,
    @Doc("Rest after a warm-up set") val warmupRest: Written? = null,
    @Doc("What plays when a rest runs out") val restSound: SoundName? = null,
    @Doc("An RPE column in the logger") val rpe: Boolean? = null,
    @Doc("Keeping score against last time while training") val raceLastTime: Boolean? = null,
    @Doc("The screen stays on during a workout") val keepScreenOn: Boolean? = null,
    @Doc("How a one-rep max is estimated") val oneRepMaxFormula: FormulaName? = null,
    @Doc("Weeks without a new best before a lift counts as stalled: 2, 3, 4, 6 or 8") val stallWeeks: Int? = null,
    @Doc("How far above the heaviest lately a target may go before it’s flagged, in percent: 5, 10, 15, 20 or 25")
    val jumpLimitPercent: Int? = null,
    @Doc(
        "What progression aims for while the weight stays: one rep more on the weakest set, on the first below the " +
            "top, on every set, or the same as last time",
    )
    val repAims: RepAimsName? = null,
    @Doc("When the weight goes up: every set at the top, the total reps of that, or the first set at the top")
    val stepUp: StepUpName? = null,
    @Doc("When it comes down: below the range twice in a row, right away, or never") val stepDown: StepDownName? = null,
    @Doc("What “last time” means: in the same routine, or anywhere") val lastTime: LastTimeName? = null,
    @Doc("The app’s look: as the phone is set, light or dark") val theme: ThemeName? = null,
    @Doc("Colors from the phone’s wallpaper") val dynamicColor: Boolean? = null,
    @Doc("The app’s glass look") val liquidGlass: Boolean? = null,
)

@Serializable
internal class SettingsShown(
    val settings: SettingsFields,
    val gyms: List<GymShown>,
)

internal val getSettings =
    reads<NoInput, SettingsShown>(
        name = "get_settings",
        title = "Settings and gyms",
        description = "Everything chosen in the app’s settings, and the gyms with the weights each has.",
    ) { SettingsShown(shown(settings()), gymsShown()) }

internal val updateSettings =
    changes<SettingsFields, SettingsFields>(
        name = "update_settings",
        title = "Change settings",
        description = "Changes the app’s settings, on every device. Only what’s given changes.",
    ) { input ->
        val measures = measures()
        val rest = input.rest?.let { measures.readSeconds(it, "rest", Measures.REST_SECONDS) }
        val warmupRest = input.warmupRest?.let { measures.readSeconds(it, "warmupRest", Measures.REST_SECONDS) }
        if (input.weeklyGoal != null && input.weeklyGoal !in WeeklyGoals.CHOICES) cantDo("weeklyGoal: from 1 to 7 days")
        oneOf(input.stallWeeks, STALL_WEEKS, "stallWeeks")
        oneOf(input.jumpLimitPercent, Settings.JUMP_LIMITS, "jumpLimitPercent")
        liora.settings.update { now ->
            now.copy(
                units =
                    Units(
                        weight = input.weightUnit ?: now.units.weight,
                        distance = input.distanceUnit ?: now.units.distance,
                        bodyLength = input.bodyLengthUnit ?: now.units.bodyLength,
                    ),
                rest =
                    RestDefaults(
                        working = rest?.seconds ?: now.rest.working,
                        warmup = warmupRest?.seconds ?: now.rest.warmup,
                    ),
                restSound = input.restSound ?: now.restSound,
                rpe = input.rpe ?: now.rpe,
                raceLastTime = input.raceLastTime ?: now.raceLastTime,
                keepScreenOn = input.keepScreenOn ?: now.keepScreenOn,
                oneRepMaxFormula = input.oneRepMaxFormula ?: now.oneRepMaxFormula,
                stallWindow = input.stallWeeks?.let { (it * DAYS_PER_WEEK).days } ?: now.stallWindow,
                jumpLimitPercent = input.jumpLimitPercent ?: now.jumpLimitPercent,
                progression = input.progression(now.progression),
                theme = input.theme ?: now.theme,
                dynamicColor = input.dynamicColor ?: now.dynamicColor,
                glass = input.liquidGlass ?: now.glass,
            )
        }
        input.weeklyGoal?.let { liora.week.setGoal(it, firstDayOfWeek()) }
        shown(settings())
    }

private fun oneOf(
    value: Int?,
    choices: List<Int>,
    field: String,
) {
    if (value != null && value !in choices) cantDo("$field: one of ${choices.joinToString()}, not $value")
}

private fun SettingsFields.progression(now: ProgressionSettings) =
    ProgressionSettings(
        repAims = repAims ?: now.repAims,
        stepUp = stepUp ?: now.stepUp,
        belowRange = stepDown ?: now.belowRange,
        lastTime = lastTime ?: now.lastTime,
    )

private fun shown(settings: Settings) =
    SettingsFields(
        weightUnit = settings.units.weight,
        distanceUnit = settings.units.distance,
        bodyLengthUnit = settings.units.bodyLength,
        weeklyGoal = settings.weeklyGoals.current.takeIf { settings.weeklyGoals.isSet },
        rest = Written(clockText(settings.rest.working.inWholeSeconds)),
        warmupRest = Written(clockText(settings.rest.warmup.inWholeSeconds)),
        restSound = settings.restSound,
        rpe = settings.rpe,
        raceLastTime = settings.raceLastTime,
        keepScreenOn = settings.keepScreenOn,
        oneRepMaxFormula = settings.oneRepMaxFormula,
        stallWeeks = (settings.stallWindow.inWholeDays / DAYS_PER_WEEK).toInt(),
        jumpLimitPercent = settings.jumpLimitPercent,
        repAims = settings.progression.repAims,
        stepUp = settings.progression.stepUp,
        stepDown = settings.progression.belowRange,
        lastTime = settings.progression.lastTime,
        theme = settings.theme,
        dynamicColor = settings.dynamicColor,
        liquidGlass = settings.glass,
    )

private const val DAYS_PER_WEEK = 7
private val STALL_WEEKS = Settings.STALL_WINDOWS.map { (it.inWholeDays / DAYS_PER_WEEK).toInt() }

/** A choice of [Settings], in words that say what it does: what it's stored as says less. */
internal abstract class SettingSerializer<E : Enum<E>>(
    name: String,
    choices: Map<E, String>,
) : KeySerializer<E>(name, choices.keys.toList(), choices::getValue)

internal object DistanceUnitKey :
    SettingSerializer<DistanceUnit>("DistanceUnit", DistanceUnit.entries.associateWith { it.long.symbol })

internal object BodyLengthKey :
    SettingSerializer<LengthUnit>("BodyLength", Units.BODY_LENGTHS.associateWith { it.symbol })

internal object RestSoundKey :
    SettingSerializer<RestSound>("RestSound", RestSound.entries.associateWith { it.name.lowercase() })

internal object FormulaKey :
    SettingSerializer<OneRepMaxFormula>("Formula", OneRepMaxFormula.entries.associateWith { it.name.lowercase() })

internal object RepAimsKey :
    SettingSerializer<RepAims>(
        "RepAims",
        mapOf(
            RepAims.WeakestSet to "weakest_set",
            RepAims.FirstBelowTop to "first_below_top",
            RepAims.EverySet to "every_set",
            RepAims.SameAsLastTime to "same_as_last_time",
        ),
    )

internal object StepUpKey :
    SettingSerializer<StepUpWhen>(
        "StepUp",
        mapOf(
            StepUpWhen.EverySetAtTop to "every_set_at_top",
            StepUpWhen.TotalReps to "total_reps",
            StepUpWhen.FirstSetAtTop to "first_set_at_top",
        ),
    )

internal object StepDownKey :
    SettingSerializer<BelowRange>(
        "StepDown",
        mapOf(
            BelowRange.TwiceInARow to "twice_in_a_row",
            BelowRange.RightAway to "right_away",
            BelowRange.Never to "never",
        ),
    )

internal object LastTimeKey :
    SettingSerializer<LastTime>(
        "LastTime",
        mapOf(LastTime.SameRoutine to "same_routine", LastTime.Anywhere to "anywhere"),
    )

internal object ThemeKey :
    SettingSerializer<ThemeMode>("Theme", ThemeMode.entries.associateWith { it.name.lowercase() })

internal typealias UnitOfDistance =
    @Serializable(with = DistanceUnitKey::class)
    DistanceUnit
internal typealias UnitOfBody =
    @Serializable(with = BodyLengthKey::class)
    LengthUnit
internal typealias SoundName =
    @Serializable(with = RestSoundKey::class)
    RestSound
internal typealias FormulaName =
    @Serializable(with = FormulaKey::class)
    OneRepMaxFormula
internal typealias RepAimsName =
    @Serializable(with = RepAimsKey::class)
    RepAims
internal typealias StepUpName =
    @Serializable(with = StepUpKey::class)
    StepUpWhen
internal typealias StepDownName =
    @Serializable(with = StepDownKey::class)
    BelowRange
internal typealias LastTimeName =
    @Serializable(with = LastTimeKey::class)
    LastTime
internal typealias ThemeName =
    @Serializable(with = ThemeKey::class)
    ThemeMode

private suspend fun Desk.gymsShown(): List<GymShown> {
    val used =
        liora.gyms.active
            .first()
            .id
    return gyms().map { it.shown(used = it.id == used) }
}
