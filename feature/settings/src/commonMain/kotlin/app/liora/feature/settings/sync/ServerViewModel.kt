package app.liora.feature.settings.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.liora.core.data.sync.HomeServerPairing
import app.liora.core.data.sync.PairingCode
import app.liora.core.data.sync.PairingResult
import app.liora.core.data.sync.PairingResult.BadAddress.Reason
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.sync.SyncState
import app.liora.core.model.SyncStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/** Why connecting didn't work. */
internal enum class ConnectProblem {
    /** The code scanned belongs to something else. */
    NotOurCode,
    ScannerNotReady,
    NotAnAddress,
    NeedsHttps,
    WrongCode,
    Unreachable,

    /** Android doesn't let Liora into the home network. */
    NotAllowed,
}

/** Connecting to a server, as far as it's got. */
internal data class ConnectState(
    val connecting: Boolean = false,
    val problem: ConnectProblem? = null,
    /** The server doesn't know this phone any more, and the user is connecting it again. */
    val again: Boolean = false,
)

internal data class ServerUiState(
    /** How syncing with the server goes; null until it's known. */
    val sync: SyncState? = null,
    val connect: ConnectState = ConnectState(),
)

/** The user's own server: connecting to it by its code, and how syncing with it goes. */
internal class ServerViewModel(
    private val repository: SyncRepository,
    private val pairing: HomeServerPairing,
    private val clock: Clock,
) : ViewModel() {
    private val connect = MutableStateFlow(ConnectState())

    val uiState: StateFlow<ServerUiState> =
        combine(repository.state(SyncStore.HomeServer), connect, ::ServerUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ServerUiState())

    /** Today, so a sync from today says so. */
    fun today(): LocalDate = clock.todayIn(TimeZone.currentSystemDefault())

    /** What a scanned code says; when it isn't a server's, the user is told. */
    fun read(scanned: String): PairingCode? =
        pairing.read(scanned).also { if (it == null) failed(ConnectProblem.NotOurCode) }

    /** Whether [address] is in the home network, which Android lets Liora into only when the user says so. */
    fun isAtHome(address: String): Boolean = pairing.isAtHome(address)

    fun failed(problem: ConnectProblem) = connect.update { it.copy(problem = problem) }

    /** Android lets Liora into the home network by now, so there's nothing left to say about that. */
    fun allowed() = connect.update { if (it.problem == ConnectProblem.NotAllowed) it.copy(problem = null) else it }

    /** Connects to the server at [address] with the [code] it shows, and syncs with it from now on. */
    fun connect(
        address: String,
        code: String,
    ) {
        if (connect.value.connecting) return
        connect.update { it.copy(connecting = true, problem = null) }
        viewModelScope.launch {
            val result = pairing.pair(address, code)
            if (result is PairingResult.Paired) {
                repository.connect(SyncStore.HomeServer, result.server, shownAs = result.address)
                connect.value = ConnectState()
            } else {
                connect.update { it.copy(connecting = false, problem = result.problem()) }
            }
        }
    }

    /** Shows the way to connect once more, for a server that has forgotten this phone. */
    fun connectAgain() {
        connect.value = ConnectState(again = true)
    }

    fun syncNow() {
        viewModelScope.launch { repository.syncNow() }
    }

    fun disconnect() {
        viewModelScope.launch { repository.disconnect(SyncStore.HomeServer) }
    }
}

private fun PairingResult.problem(): ConnectProblem? =
    when (this) {
        is PairingResult.Paired -> {
            null
        }

        PairingResult.WrongCode -> {
            ConnectProblem.WrongCode
        }

        PairingResult.Unreachable -> {
            ConnectProblem.Unreachable
        }

        is PairingResult.BadAddress -> {
            if (reason ==
                Reason.NeedsHttps
            ) {
                ConnectProblem.NeedsHttps
            } else {
                ConnectProblem.NotAnAddress
            }
        }
    }
