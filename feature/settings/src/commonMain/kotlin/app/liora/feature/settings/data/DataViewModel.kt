package app.liora.feature.settings.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.liora.core.data.backup.BackupContents
import app.liora.core.data.backup.BackupRepository
import app.liora.core.data.backup.CopyRepository
import app.liora.core.data.backup.CsvExport
import app.liora.core.data.backup.ExportFileException
import app.liora.core.data.backup.InvalidBackupException
import app.liora.core.data.backup.NewerBackupException
import app.liora.core.data.backup.WentBack
import app.liora.core.data.health.HealthAccess
import app.liora.core.data.health.HealthRepository
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.sync.SyncState
import app.liora.core.domain.CsvContent
import app.liora.core.model.SyncStore
import app.liora.feature.settings.copies.GoBackFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.Instant

/** What the Data section is busy with. */
enum class DataWork { BackingUp, Reading, Restoring, Exporting }

/** How a piece of work ended, shown once. */
enum class DataMessage {
    BackupSaved,
    Restored,
    NothingNew,
    CsvSaved,
    BodyCsvSaved,
    BothCsvSaved,
    SaveFailed,
    ReadFailed,
    NotABackup,
    NewerBackup,
}

/** What a backup holds, shown before it's restored. */
data class BackupSummary(
    val exportedAt: Instant,
    val workouts: Int,
    val routines: Int,
    val customExercises: Int,
    val measurements: Int,
    val photos: Int,
)

data class DataUiState(
    val working: DataWork? = null,
    /** A backup that was read and waits for the user to restore it. */
    val pending: BackupSummary? = null,
    val message: DataMessage? = null,
)

/**
 * Backing up, restoring and exporting, one at a time. The work itself finishes even if the screen
 * closes (see [BackupRepository]); only the message about it is lost then.
 */
class DataViewModel(
    private val backups: BackupRepository,
    copies: CopyRepository,
    private val csv: CsvExport,
    sync: SyncRepository,
    private val health: HealthRepository,
    private val clock: Clock,
) : ViewModel() {
    private val state = MutableStateFlow(DataUiState())
    val uiState: StateFlow<DataUiState> = state.asStateFlow()

    /** Whether Liora syncs with Google Drive and how it's going, for its row; null until it's known. */
    val sync: StateFlow<SyncState?> =
        sync
            .state(SyncStore.GoogleDrive)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SYNC_STOP_TIMEOUT_MS), null)

    /** The last time going back to a copy, while it can be undone. */
    val wentBack: StateFlow<WentBack?> =
        copies.wentBack.stateIn(viewModelScope, SharingStarted.WhileSubscribed(SYNC_STOP_TIMEOUT_MS), null)

    /** Going back to a backup file, or undoing the last time. */
    internal val goingBack = GoBackFlow(copies, viewModelScope)

    /** What Health Connect lets Liora do, for its row; null until it's been asked. */
    val healthAccess: StateFlow<HealthAccess?> = health.access

    /** Asks Health Connect again, e.g. when Settings comes back into view. */
    fun refreshHealth() {
        viewModelScope.launch { health.refresh() }
    }

    private var pending: BackupContents? = null

    /** Today, which names the files. */
    fun today(): LocalDate = clock.todayIn(TimeZone.currentSystemDefault())

    fun backUp(destination: String) =
        run(DataWork.BackingUp) {
            backups.backUp(destination)
            DataMessage.BackupSaved
        }

    /** Reads the backup at [source]; restoring it waits for [restore]. */
    fun read(source: String) =
        run(DataWork.Reading) {
            val contents = backups.read(source)
            pending = contents
            state.update { it.copy(pending = contents.summary()) }
            null
        }

    fun restore() {
        val contents = pending ?: return
        pending = null
        state.update { it.copy(pending = null) }
        run(DataWork.Restoring) {
            if (backups.restore(contents) > 0) DataMessage.Restored else DataMessage.NothingNew
        }
    }

    /** Goes back to the backup that was read instead of restoring it: first a look at what that changes. */
    fun goBackInstead() {
        val contents = pending ?: return
        cancelRestore()
        goingBack.look(contents.exportedAt.toString()) { look(contents) }
    }

    fun cancelRestore() {
        pending = null
        state.update { it.copy(pending = null) }
    }

    /** Exports [content] as CSV, with exercise names in [language] and unnamed workouts called [untitled]. */
    fun exportCsv(
        destination: String,
        content: CsvContent,
        language: String,
        untitled: String,
    ) = run(DataWork.Exporting) {
        csv.export(destination, content, language, untitled, TimeZone.currentSystemDefault())
        when (content) {
            CsvContent.Workouts -> DataMessage.CsvSaved
            CsvContent.Body -> DataMessage.BodyCsvSaved
            CsvContent.Both -> DataMessage.BothCsvSaved
        }
    }

    fun messageShown() {
        state.update { it.copy(message = null) }
    }

    /** Does [block] unless something else is running; it returns the message to show, if any. */
    private fun run(
        work: DataWork,
        block: suspend () -> DataMessage?,
    ) {
        if (state.value.working != null) return
        state.update { it.copy(working = work, message = null) }
        viewModelScope.launch {
            val message =
                try {
                    block()
                } catch (_: ExportFileException) {
                    if (work == DataWork.Reading ||
                        work == DataWork.Restoring
                    ) {
                        DataMessage.ReadFailed
                    } else {
                        DataMessage.SaveFailed
                    }
                } catch (_: InvalidBackupException) {
                    DataMessage.NotABackup
                } catch (_: NewerBackupException) {
                    DataMessage.NewerBackup
                }
            state.update { it.copy(working = null, message = message) }
        }
    }
}

private fun BackupContents.summary() =
    BackupSummary(
        exportedAt = exportedAt,
        workouts = workouts,
        routines = routines,
        customExercises = customExercises,
        measurements = measurements,
        photos = photos,
    )

private const val SYNC_STOP_TIMEOUT_MS = 5_000L
