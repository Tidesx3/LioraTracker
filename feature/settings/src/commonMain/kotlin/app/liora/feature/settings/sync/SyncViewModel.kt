package app.liora.feature.settings.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.liora.core.data.sync.SyncRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/** The places to sync with, and how each is going; null until it's known. */
internal class SyncViewModel(
    private val repository: SyncRepository,
    private val clock: Clock,
) : ViewModel() {
    val stores: StateFlow<SyncStores?> =
        repository
            .stores()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** Today, so a sync from today says so. */
    fun today(): LocalDate = clock.todayIn(TimeZone.currentSystemDefault())

    fun syncNow() {
        viewModelScope.launch { repository.syncNow() }
    }
}

/** How long a sync screen keeps watching after it's gone, so turning the phone doesn't start it over. */
internal const val STOP_TIMEOUT_MS = 5_000L
