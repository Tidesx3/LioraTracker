package app.liora.feature.train

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.liora.core.data.sync.SyncAnswer
import app.liora.core.data.sync.SyncRepository
import app.liora.core.designsystem.component.LioraPullToRefresh
import app.liora.core.designsystem.component.RefreshPhase
import app.liora.core.model.SyncStore
import app.liora.feature.train.resources.Res
import app.liora.feature.train.resources.sync_done
import app.liora.feature.train.resources.sync_drive
import app.liora.feature.train.resources.sync_long
import app.liora.feature.train.resources.sync_needs_you
import app.liora.feature.train.resources.sync_neither
import app.liora.feature.train.resources.sync_one_away
import app.liora.feature.train.resources.sync_one_later
import app.liora.feature.train.resources.sync_open
import app.liora.feature.train.resources.sync_out_of_reach
import app.liora.feature.train.resources.sync_running
import app.liora.feature.train.resources.sync_server
import app.liora.feature.train.resources.sync_waiting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.milliseconds

/**
 * Pulling the Train tab down syncs right away, with every store that's connected. Leaving the tab doesn't
 * stop anything: the syncs run in the background, and this only waits to say how they went.
 */
internal class PullToSync(
    private val sync: SyncRepository,
    private val scope: CoroutineScope,
) {
    private val going = MutableStateFlow(RefreshPhase.Idle)
    private val mutableNews = MutableStateFlow<SyncNews?>(null)

    /** Null while Liora syncs with nothing: then there's nothing to pull for. */
    val phase: StateFlow<RefreshPhase?> =
        combine(going, sync.isOn) { phase, on -> phase.takeIf { on } }
            .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    /** What didn't go through, until it's been shown. */
    val news: StateFlow<SyncNews?> = mutableNews

    fun pull() {
        if (going.value != RefreshPhase.Idle) return
        going.value = RefreshPhase.Working
        mutableNews.value = null
        scope.launch {
            try {
                var answers = emptyMap<SyncStore, SyncAnswer>()
                // Over in a blink, nobody would see that anything happened.
                joinAll(launch { delay(AT_LEAST) }, launch { answers = sync.syncAndWait() })
                mutableNews.value = syncNews(answers)
                if (SyncAnswer.Done in answers.values && SyncAnswer.NeedsYou !in answers.values) {
                    going.value = RefreshPhase.Done
                    delay(TICK_SHOWS)
                }
            } finally {
                going.value = RefreshPhase.Idle
            }
        }
    }

    fun newsShown() {
        mutableNews.value = null
    }

    private companion object {
        val AT_LEAST = 700.milliseconds
        val TICK_SHOWS = 900.milliseconds
    }
}

/** What to say after a sync that didn't quite go through, and whether Settings can help. */
internal data class SyncNews(
    val text: StringResource,
    /** The stores the text names, in its order. */
    val stores: List<SyncStore> = emptyList(),
    val opensSettings: Boolean = false,
)

/** What's worth saying about [answers]; nothing when all is in step, as the tick says that. */
internal fun syncNews(answers: Map<SyncStore, SyncAnswer>): SyncNews? {
    fun first(vararg any: SyncAnswer) = answers.entries.firstOrNull { it.value in any }?.key
    val stuck = first(SyncAnswer.NeedsYou)
    val inStep = first(SyncAnswer.Done)
    val away = first(SyncAnswer.Unreachable)
    val later = first(SyncAnswer.StillGoing, SyncAnswer.Waiting)
    return when {
        stuck != null -> SyncNews(Res.string.sync_needs_you, listOf(stuck), opensSettings = true)
        inStep != null && away != null -> SyncNews(Res.string.sync_one_away, listOf(inStep, away))
        inStep != null && later != null -> SyncNews(Res.string.sync_one_later, listOf(inStep, later))
        SyncAnswer.StillGoing in answers.values -> SyncNews(Res.string.sync_long)
        later != null -> SyncNews(Res.string.sync_waiting)
        away == null -> null
        answers.size > 1 -> SyncNews(Res.string.sync_neither)
        else -> SyncNews(Res.string.sync_out_of_reach, listOf(away))
    }
}

/** The pull for the tab's scaffold; null while there's nothing to sync with. */
@Composable
internal fun PullToSync.asRefresh(): LioraPullToRefresh? {
    val phase by phase.collectAsStateWithLifecycle()
    return phase?.let {
        LioraPullToRefresh(
            phase = it,
            workingLabel = stringResource(Res.string.sync_running),
            doneLabel = stringResource(Res.string.sync_done),
            onRefresh = ::pull,
        )
    }
}

/** Says in [snackbar] what didn't go through. */
@Composable
internal fun SyncNewsEffect(
    pull: PullToSync,
    snackbar: SnackbarHostState,
    onOpenSync: () -> Unit,
) {
    val news by pull.news.collectAsStateWithLifecycle()
    val openSync by rememberUpdatedState(onOpenSync)
    LaunchedEffect(news) {
        val shown = news ?: return@LaunchedEffect
        val answer =
            snackbar.showSnackbar(
                message = shown.message(),
                actionLabel = if (shown.opensSettings) getString(Res.string.sync_open) else null,
                duration = SnackbarDuration.Long,
            )
        pull.newsShown()
        if (answer == SnackbarResult.ActionPerformed) openSync()
    }
}

/** None of the texts names more than two stores. */
private suspend fun SyncNews.message(): String {
    val names = stores.map { getString(it.shownName) }
    return when (names.size) {
        0 -> getString(text)
        1 -> getString(text, names.first())
        else -> getString(text, names.first(), names.last())
    }
}

private val SyncStore.shownName: StringResource
    get() =
        when (this) {
            SyncStore.HomeServer -> Res.string.sync_server
            SyncStore.GoogleDrive -> Res.string.sync_drive
        }
