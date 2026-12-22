package app.liora.feature.walkthrough

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.liora.core.data.backup.BackupRepository
import app.liora.core.data.backup.ExportFileException
import app.liora.core.data.backup.InvalidBackupException
import app.liora.core.data.backup.NewerBackupException
import app.liora.core.data.settings.SettingsRepository
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.walkthrough.WalkthroughRepository
import app.liora.core.data.workout.WeekProgressRepository
import app.liora.core.domain.WeeklyGoals
import app.liora.core.model.DistanceUnit
import app.liora.core.model.LengthUnit
import app.liora.core.model.SyncStore
import app.liora.core.model.Units
import app.liora.core.model.WeightUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek

/** What the walkthrough's choices stand at; null until read. */
internal data class WalkthroughUiState(
    val weightUnit: WeightUnit? = null,
    /** The account synced to, once sync is on. */
    val syncAccount: String? = null,
    /** The weekly goal, once one is chosen. */
    val weeklyGoal: Int? = null,
    /** How restoring a backup went, once one was picked. */
    val restore: RestoreState? = null,
)

/** A backup picked on the last page: being restored, then how it went. */
internal enum class RestoreState { Restoring, Restored, NothingNew, ReadFailed, NotABackup, NewerBackup }

class WalkthroughViewModel(
    private val settings: SettingsRepository,
    private val sync: SyncRepository,
    private val walkthrough: WalkthroughRepository,
    private val weeks: WeekProgressRepository,
    private val backups: BackupRepository,
) : ViewModel() {
    private val restore = MutableStateFlow<RestoreState?>(null)

    internal val uiState: StateFlow<WalkthroughUiState> =
        combine(settings.settings, sync.state(SyncStore.GoogleDrive), restore) { settings, drive, restore ->
            WalkthroughUiState(
                weightUnit = settings.units.weight,
                syncAccount = drive.account,
                weeklyGoal = settings.weeklyGoals.takeIf { it.isSet }?.current,
                restore = restore,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), WalkthroughUiState())

    /** Weight in [unit], and distances and body measurements to match. Settings has the details. */
    internal fun chooseWeightUnit(unit: WeightUnit) {
        viewModelScope.launch {
            settings.update { current ->
                if (current.units.weight == unit) current else current.copy(units = unitsFor(unit))
            }
        }
    }

    /** Aims for [days] training days a week, from this week on as the locale starts weeks. */
    internal fun chooseWeeklyGoal(
        days: Int,
        firstDayOfWeek: DayOfWeek,
    ) {
        viewModelScope.launch { weeks.setGoal(days, firstDayOfWeek) }
    }

    /**
     * The page about the streak came up: without a goal yet, the suggested one is chosen, so what the page
     * shows selected is what's saved. A goal chosen before, say on a walkthrough seen again, stays.
     */
    internal fun suggestWeeklyGoal(firstDayOfWeek: DayOfWeek) {
        viewModelScope.launch {
            if (!settings.current().weeklyGoals.isSet) weeks.setGoal(WeeklyGoals.SUGGESTED, firstDayOfWeek)
        }
    }

    /**
     * Restores the backup at [source] right away. Unlike Settings, nothing asks first: a restore only adds
     * what this phone lacks and newer versions of what it has, and here the user just picked the file.
     */
    internal fun restore(source: String) {
        if (restore.value == RestoreState.Restoring) return
        restore.value = RestoreState.Restoring
        viewModelScope.launch {
            restore.value =
                try {
                    if (backups.restore(backups.read(source)) > 0) RestoreState.Restored else RestoreState.NothingNew
                } catch (_: ExportFileException) {
                    RestoreState.ReadFailed
                } catch (_: InvalidBackupException) {
                    RestoreState.NotABackup
                } catch (_: NewerBackupException) {
                    RestoreState.NewerBackup
                }
        }
    }

    /** Google granted access to [account]'s Drive: sync to it from now on. */
    internal fun connected(account: String) {
        viewModelScope.launch { sync.connect(SyncStore.GoogleDrive, account) }
    }

    /** Done: the app shell comes back as this lands. */
    internal fun finish() {
        viewModelScope.launch { walkthrough.finish() }
    }

    private fun unitsFor(weight: WeightUnit): Units =
        when (weight) {
            WeightUnit.Kilogram -> Units()
            WeightUnit.Pound -> Units(weight, DistanceUnit.Mile, LengthUnit.Inch)
        }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
