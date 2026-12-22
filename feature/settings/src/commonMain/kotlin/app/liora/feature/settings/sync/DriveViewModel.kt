package app.liora.feature.settings.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.sync.SyncState
import app.liora.core.model.SyncStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/** Whether Liora syncs with Google Drive, and how it's going; null until it's known. */
internal class DriveViewModel(
    private val repository: SyncRepository,
    private val clock: Clock,
) : ViewModel() {
    val sync: StateFlow<SyncState?> =
        repository
            .state(SyncStore.GoogleDrive)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** Today, so a sync from today says so. */
    fun today(): LocalDate = clock.todayIn(TimeZone.currentSystemDefault())

    /** Google granted access to [account]'s Drive: sync to it from now on. */
    fun connected(account: String) {
        viewModelScope.launch { repository.connect(SyncStore.GoogleDrive, account) }
    }

    fun syncNow() {
        viewModelScope.launch { repository.syncNow() }
    }

    fun disconnect() {
        viewModelScope.launch { repository.disconnect(SyncStore.GoogleDrive) }
    }
}
