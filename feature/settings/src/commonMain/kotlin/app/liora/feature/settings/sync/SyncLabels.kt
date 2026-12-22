package app.liora.feature.settings.sync

import androidx.compose.runtime.Composable
import app.liora.core.data.sync.SyncProblem
import app.liora.core.data.sync.SyncState
import app.liora.core.designsystem.util.rememberDateFormatter
import app.liora.core.designsystem.util.rememberNumberFormatter
import app.liora.core.model.SyncStore
import app.liora.feature.settings.resources.Res
import app.liora.feature.settings.resources.sync_account
import app.liora.feature.settings.resources.sync_all_in
import app.liora.feature.settings.resources.sync_disconnect_body
import app.liora.feature.settings.resources.sync_drive_pitch
import app.liora.feature.settings.resources.sync_problem_full
import app.liora.feature.settings.resources.sync_problem_newer_app
import app.liora.feature.settings.resources.sync_problem_sign_in
import app.liora.feature.settings.resources.sync_problem_unreachable
import app.liora.feature.settings.resources.sync_row_away
import app.liora.feature.settings.resources.sync_row_never
import app.liora.feature.settings.resources.sync_row_off
import app.liora.feature.settings.resources.sync_row_on
import app.liora.feature.settings.resources.sync_row_running
import app.liora.feature.settings.resources.sync_row_today
import app.liora.feature.settings.resources.sync_server_address
import app.liora.feature.settings.resources.sync_server_all_in
import app.liora.feature.settings.resources.sync_server_disconnect_body
import app.liora.feature.settings.resources.sync_server_pitch
import app.liora.feature.settings.resources.sync_server_problem_away
import app.liora.feature.settings.resources.sync_server_problem_full
import app.liora.feature.settings.resources.sync_server_problem_unknown
import app.liora.feature.settings.resources.sync_server_space
import app.liora.feature.settings.resources.sync_server_title
import app.liora.feature.settings.resources.sync_server_waiting_body
import app.liora.feature.settings.resources.sync_space
import app.liora.feature.settings.resources.sync_space_gb
import app.liora.feature.settings.resources.sync_space_kb
import app.liora.feature.settings.resources.sync_space_mb
import app.liora.feature.settings.resources.sync_waiting_body
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** How each store is talked about. */
internal class StoreWords(
    val name: StringResource,
    /** What it is, while it's off. */
    val pitch: StringResource,
    /** What the account is called: Drive has one, the server an address. */
    val account: StringResource,
    val allIn: StringResource,
    val waitingBody: PluralStringResource,
    val space: StringResource,
    val disconnectBody: StringResource,
)

internal val SyncStore.words: StoreWords
    get() =
        when (this) {
            SyncStore.HomeServer -> ServerWords
            SyncStore.GoogleDrive -> DriveWords
        }

private val ServerWords =
    StoreWords(
        name = Res.string.sync_server_title,
        pitch = Res.string.sync_server_pitch,
        account = Res.string.sync_server_address,
        allIn = Res.string.sync_server_all_in,
        waitingBody = Res.plurals.sync_server_waiting_body,
        space = Res.string.sync_server_space,
        disconnectBody = Res.string.sync_server_disconnect_body,
    )

private val DriveWords =
    StoreWords(
        name = Res.string.sync_account,
        pitch = Res.string.sync_drive_pitch,
        account = Res.string.sync_account,
        allIn = Res.string.sync_all_in,
        waitingBody = Res.plurals.sync_waiting_body,
        space = Res.string.sync_space,
        disconnectBody = Res.string.sync_disconnect_body,
    )

/** Where syncing stands altogether in a few words: off, or what the store with the most telling news says. */
@Composable
internal fun syncStatusText(
    stores: SyncStores,
    today: LocalDate,
): String {
    val (store, state) = stores.telling ?: return stringResource(Res.string.sync_row_off)
    return syncStatusText(store, state, today)
}

/** Where syncing with one [store] stands: running, a problem, or when it last went through. */
@Composable
internal fun syncStatusText(
    store: SyncStore,
    state: SyncState,
    today: LocalDate,
): String {
    val problem = state.problem
    return when {
        state.running -> stringResource(Res.string.sync_row_running)
        problem == SyncProblem.Unreachable -> stringResource(Res.string.sync_row_away)
        problem != null -> stringResource(problem.text(store))
        else -> lastSyncedText(state, today)
    }
}

/** When sync last went through: "Synced today at 18:42", or the day before that. */
@Composable
internal fun lastSyncedText(
    state: SyncState,
    today: LocalDate,
): String {
    val dates = rememberDateFormatter()
    val last = state.lastSynced?.toLocalDateTime(TimeZone.currentSystemDefault())
    return when {
        last == null -> stringResource(Res.string.sync_row_never)
        last.date == today -> stringResource(Res.string.sync_row_today, dates.time(last.time))
        else -> stringResource(Res.string.sync_row_on, dates.longDate(last.date), dates.time(last.time))
    }
}

/** A size the way Drive shows one, in the locale's numbers: "640 KB", "2.4 MB", "1.2 GB". */
@Composable
internal fun storageText(bytes: Long): String {
    val numbers = rememberNumberFormatter()
    return when {
        bytes < MEGABYTE -> {
            // A few bytes still count as one kilobyte, so it never reads as nothing at all.
            val kilobytes = if (bytes == 0L) 0L else maxOf(1L, (bytes + KILOBYTE / 2) / KILOBYTE)
            stringResource(Res.string.sync_space_kb, numbers.format(kilobytes.toInt()))
        }

        bytes < GIGABYTE -> {
            stringResource(Res.string.sync_space_mb, numbers.format(bytes.toDouble() / MEGABYTE, maxFractionDigits = 1))
        }

        else -> {
            stringResource(Res.string.sync_space_gb, numbers.format(bytes.toDouble() / GIGABYTE, maxFractionDigits = 1))
        }
    }
}

// Decimal units, as Drive and Android's file sizes count.
private const val KILOBYTE = 1_000L
private const val MEGABYTE = 1_000_000L
private const val GIGABYTE = 1_000_000_000L

internal fun SyncProblem.text(store: SyncStore): StringResource {
    val server = store == SyncStore.HomeServer
    return when (this) {
        SyncProblem.Unreachable -> {
            if (server) Res.string.sync_server_problem_away else Res.string.sync_problem_unreachable
        }

        SyncProblem.SignInNeeded -> {
            if (server) Res.string.sync_server_problem_unknown else Res.string.sync_problem_sign_in
        }

        SyncProblem.StoreFull -> {
            if (server) Res.string.sync_server_problem_full else Res.string.sync_problem_full
        }

        SyncProblem.NewerApp -> {
            Res.string.sync_problem_newer_app
        }
    }
}
