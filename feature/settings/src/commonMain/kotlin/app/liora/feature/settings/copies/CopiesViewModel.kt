package app.liora.feature.settings.copies

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.liora.core.data.backup.CopyRepository
import app.liora.core.data.backup.DatedCopy
import app.liora.core.data.backup.WentBack
import app.liora.core.model.SyncStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

internal data class CopiesUiState(
    /** The copies, newest first; null while they're being fetched, or when they can't be ([problem]). */
    val copies: List<DatedCopy>? = null,
    val problem: CopyProblem? = null,
    /** The last time going back, while it can be undone. */
    val wentBack: WentBack? = null,
    val goBack: GoBackState = GoBackState(),
)

/** The dated copies in Google Drive, and going back to one. */
internal class CopiesViewModel(
    private val copies: CopyRepository,
    private val clock: Clock,
) : ViewModel() {
    private val fetched = MutableStateFlow(CopiesUiState())
    private val goingBack = GoBackFlow(copies, viewModelScope)

    val uiState: StateFlow<CopiesUiState> =
        combine(fetched, copies.wentBack, goingBack.state) { fetched, wentBack, goBack ->
            fetched.copy(wentBack = wentBack, goBack = goBack)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CopiesUiState())

    init {
        load()
    }

    /** Today, so today's copy says so. */
    fun today(): LocalDate = clock.todayIn(TimeZone.currentSystemDefault())

    fun load() {
        fetched.value = CopiesUiState()
        viewModelScope.launch {
            fetched.value =
                orProblem({ CopiesUiState(copies = copies.copies(SyncStore.GoogleDrive)) }) { problem ->
                    CopiesUiState(problem = problem)
                }
        }
    }

    fun look(copy: DatedCopy) = goingBack.look(copy.id) { look(SyncStore.GoogleDrive, copy) }

    fun lookBefore() = goingBack.lookBefore()

    fun goBack() = goingBack.goBack()

    fun dismiss() = goingBack.dismiss()

    fun messageShown() {
        // A copy that's gone is one the list shouldn't show any more.
        val gone = goingBack.state.value.message == GoBackMessage.Failed(CopyProblem.Gone)
        goingBack.messageShown()
        if (gone) load()
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
