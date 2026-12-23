package app.liora.feature.train

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.liora.core.data.exercise.ExerciseRepository
import app.liora.core.data.routine.RotationRepository
import app.liora.core.data.routine.RoutineRepository
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.update.UpdateRepository
import app.liora.core.data.workout.ActiveWorkoutRepository
import app.liora.core.data.workout.WeekProgressRepository
import app.liora.core.data.workout.WorkoutHistoryRepository
import app.liora.core.domain.RotationTurn
import app.liora.core.domain.TrainingCalendar
import app.liora.core.domain.WeekProgress
import app.liora.core.domain.update.UpdateState
import app.liora.core.domain.update.release
import app.liora.core.model.Routine
import app.liora.core.model.RoutineFolder
import app.liora.feature.train.routine.RoutineDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlin.time.Instant

/** A routine as a card: its exercises reduced to names, and when it was last trained, if ever. */
data class RoutineCardState(
    val routine: Routine,
    val exerciseNames: List<String>,
    val lastDone: LastDone? = null,
)

/** Routines under a folder; [folder] is null for routines outside any folder. */
data class RoutineSection(
    val folder: RoutineFolder?,
    val routines: List<RoutineCardState>,
)

data class TrainUiState(
    val hasActiveWorkout: Boolean = false,
    val sections: List<RoutineSection> = emptyList(),
    val folders: List<RoutineFolder> = emptyList(),
    val loading: Boolean = true,
    val dialog: RoutineDialog? = null,
    /** Sync has stopped until the user does something in Settings. */
    val settingsNeedYou: Boolean = false,
    /** What's next in each rotation, the one trained most recently first. */
    val turns: List<RotationTurn> = emptyList(),
    val updateState: UpdateState = UpdateState.Off,
    /** This week against the weekly goal, and the streak; null until worked out. */
    val week: WeekProgress? = null,
) {
    /** A newer Liora for the top of the tab: until it's installed, unless Not now was tapped on it. */
    val update: UpdateState? get() =
        updateState.takeIf { it.release != null && !(it is UpdateState.Available && it.dismissed) }

    val isEmpty: Boolean get() = folders.isEmpty() && sections.all { it.routines.isEmpty() }

    /** The routine up next in each rotation. */
    val nextRoutineIds: Set<String> get() = turns.map { it.nextRoutineId }.toSet()

    /** The rotation trained most recently and its routine up next, for the top of the tab. */
    val nextUp: Pair<RoutineFolder, RoutineCardState>? get() {
        val turn = turns.firstOrNull() ?: return null
        val section = sections.firstOrNull { it.folder?.id == turn.folderId } ?: return null
        val card = section.routines.firstOrNull { it.routine.id == turn.nextRoutineId } ?: return null
        return section.folder?.let { it to card }
    }
}

// One function per user intent; the tab gathers routines, workouts, sync, updates and the week.
@Suppress("TooManyFunctions", "LongParameterList")
class TrainViewModel(
    private val activeWorkouts: ActiveWorkoutRepository,
    private val routines: RoutineRepository,
    exercises: ExerciseRepository,
    sync: SyncRepository,
    rotations: RotationRepository,
    private val updates: UpdateRepository,
    private val weeks: WeekProgressRepository,
    history: WorkoutHistoryRepository,
) : ViewModel() {
    private val language = MutableStateFlow<String?>(null)

    /** Where the locale starts its weeks. */
    private val firstDayOfWeek = MutableStateFlow<DayOfWeek?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val week: Flow<WeekProgress?> =
        firstDayOfWeek
            .filterNotNull()
            .flatMapLatest { weeks.progress(it) }
            .onStart<WeekProgress?> { emit(null) }
    private val dialog = MutableStateFlow<RoutineDialog?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val exerciseNames: Flow<Map<String, String>> =
        language
            .filterNotNull()
            .flatMapLatest { exercises.observeExercises(it) }
            .map { all -> all.associate { it.id to it.name } }
            .flowOn(Dispatchers.Default)
            .onStart { emit(emptyMap()) }

    internal val pullToSync = PullToSync(sync, viewModelScope)

    val uiState: StateFlow<TrainUiState> =
        combine(
            activeWorkouts.activeWorkout,
            routines.routines,
            routines.folders,
            exerciseNames,
            dialog,
        ) { active, all, folders, names, openDialog ->
            TrainUiState(
                hasActiveWorkout = active != null,
                sections = sections(all, folders, names),
                folders = folders,
                loading = false,
                dialog = openDialog,
            )
        }.combine(sync.needsYou.distinctUntilChanged()) { state, needsYou ->
            state.copy(settingsNeedYou = needsYou)
        }.combine(rotations.turns) { state, turns ->
            state.copy(turns = turns)
        }.combine(updates.state) { state, update ->
            state.copy(updateState = update)
        }.combine(week) { state, progress ->
            state.copy(week = progress)
        }.combine(history.lastDoneByRoutine) { state, lastDone ->
            // Seen from the week card's today, so the whole tab counts days alike.
            val today = state.week?.today
            if (today == null) state else state.copy(sections = state.sections.withLastDone(lastDone, today))
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrainUiState())

    /** Each card with the day its routine was last trained, where the user is. */
    private fun List<RoutineSection>.withLastDone(
        lastDone: Map<String, Instant>,
        today: LocalDate,
    ): List<RoutineSection> {
        val zone = TimeZone.currentSystemDefault()
        val days = lastDone.mapValues { (_, start) -> LastDone(TrainingCalendar.dayOf(start, zone), today) }
        return map { section ->
            section.copy(routines = section.routines.map { it.copy(lastDone = days[it.routine.id]) })
        }
    }

    fun setLanguage(value: String) {
        language.value = value
    }

    fun setFirstDayOfWeek(value: DayOfWeek) {
        firstDayOfWeek.value = value
    }

    /** Aims for [days] training days a week from this week on. */
    fun setGoal(days: Int) {
        val firstDay = firstDayOfWeek.value ?: return
        viewModelScope.launch { weeks.setGoal(days, firstDay) }
    }

    fun startEmptyWorkout() {
        viewModelScope.launch { activeWorkouts.startEmptyWorkout() }
    }

    /** Starts [routineId] and returns true, or asks to finish the running workout first and returns false. */
    fun startRoutine(routineId: String): Boolean {
        if (uiState.value.hasActiveWorkout) {
            dialog.value = RoutineDialog.WorkoutInProgress
            return false
        }
        viewModelScope.launch { activeWorkouts.startFromRoutine(routineId) }
        return true
    }

    fun update() {
        viewModelScope.launch { updates.update() }
    }

    fun installUpdate() {
        viewModelScope.launch { updates.install() }
    }

    fun dismissUpdate() {
        viewModelScope.launch { updates.dismiss() }
    }

    fun showDialog(value: RoutineDialog) {
        dialog.value = value
    }

    fun dismissDialog() {
        dialog.value = null
    }

    fun createFolder(name: String) = write { routines.createFolder(name) }

    fun renameFolder(
        id: String,
        name: String,
    ) = write { routines.renameFolder(id, name) }

    fun deleteFolder(id: String) = write { routines.deleteFolder(id) }

    fun setRotation(
        id: String,
        rotation: Boolean,
    ) = write { routines.setRotation(id, rotation) }

    fun moveRoutine(
        routineId: String,
        folderId: String?,
    ) = write { routines.moveToFolder(routineId, folderId) }

    fun duplicateRoutine(
        routineId: String,
        name: String,
    ) = write { routines.duplicate(routineId, name) }

    fun deleteRoutine(routineId: String) = write { routines.delete(routineId) }

    private fun write(block: suspend () -> Unit) {
        dialog.value = null
        viewModelScope.launch { block() }
    }
}

private fun sections(
    routines: List<Routine>,
    folders: List<RoutineFolder>,
    names: Map<String, String>,
): List<RoutineSection> {
    val folderIds = folders.map { it.id }.toSet()
    // A routine whose folder is gone (deleted on another device) shows outside any folder.
    val byFolder = routines.groupBy { it.folderId?.takeIf { id -> id in folderIds } }

    fun cards(folderId: String?) =
        byFolder[folderId].orEmpty().map { routine ->
            RoutineCardState(routine, routine.exercises.mapNotNull { names[it.exerciseId] })
        }
    return listOf(RoutineSection(null, cards(null))) + folders.map { RoutineSection(it, cards(it.id)) }
}
