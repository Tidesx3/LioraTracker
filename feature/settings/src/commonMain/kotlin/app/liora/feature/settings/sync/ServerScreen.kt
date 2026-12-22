package app.liora.feature.settings.sync

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.liora.core.data.sync.SyncProblem
import app.liora.core.designsystem.component.BackButton
import app.liora.core.designsystem.component.LioraButton
import app.liora.core.designsystem.component.LioraScaffold
import app.liora.core.designsystem.component.LioraTopAppBar
import app.liora.core.model.SyncStore
import app.liora.core.ui.LocalHomeServerScreens
import app.liora.core.ui.ScannedCode
import app.liora.feature.settings.resources.Res
import app.liora.feature.settings.resources.sync_server_allow
import app.liora.feature.settings.resources.sync_server_backups
import app.liora.feature.settings.resources.sync_server_not_allowed
import app.liora.feature.settings.resources.sync_server_reconnect
import app.liora.feature.settings.resources.sync_server_title
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ServerScreen(
    viewModel: ServerViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val screens = LocalHomeServerScreens.current
    val scope = rememberCoroutineScope()
    var address by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    // It can change in Android's settings while Liora is in the background.
    var allowed by remember { mutableStateOf(true) }
    LifecycleResumeEffect(screens) {
        allowed = screens.mayReachHome()
        if (allowed) viewModel.allowed()
        onPauseOrDispose {}
    }

    suspend fun connect() {
        // Android asks before an app may talk to anything in the home network: now that it's about to.
        val mayConnect = !viewModel.isAtHome(address) || screens.mayReachHome() || screens.askToReachHome()
        allowed = screens.mayReachHome()
        if (mayConnect) viewModel.connect(address, code) else viewModel.failed(ConnectProblem.NotAllowed)
    }

    ServerContent(
        state = uiState,
        entry = ConnectEntry(address, code),
        today = viewModel.today(),
        // Only an address at home needs it, and only until it's allowed.
        shutOut = !allowed && viewModel.isAtHome(uiState.sync?.account.orEmpty()),
        actions =
            ServerActions(
                onEntry = { entry ->
                    address = entry.address
                    code = entry.code
                },
                onScan = {
                    scope.launch {
                        when (val scanned = screens.scanCode()) {
                            is ScannedCode.Found -> {
                                viewModel.read(scanned.text)?.let { found ->
                                    address = found.address
                                    code = found.code
                                    connect()
                                }
                            }

                            ScannedCode.Cancelled -> {
                                Unit
                            }

                            ScannedCode.Unavailable -> {
                                viewModel.failed(ConnectProblem.ScannerNotReady)
                            }
                        }
                    }
                },
                onConnect = { scope.launch { connect() } },
                onAllow = {
                    scope.launch {
                        if (screens.askToReachHome(orSettings = true)) {
                            allowed = true
                            if (code.isBlank()) viewModel.syncNow() else connect()
                        }
                    }
                },
                onConnectAgain = {
                    // It's likely where it was: only the code is new.
                    address = uiState.sync?.account.orEmpty()
                    code = ""
                    viewModel.connectAgain()
                },
                onSyncNow = viewModel::syncNow,
                onDisconnect = viewModel::disconnect,
            ),
        onBack = onBack,
        modifier = modifier,
    )
}

/** What the user does on the server's page. */
internal class ServerActions(
    val onEntry: (ConnectEntry) -> Unit,
    val onScan: () -> Unit,
    val onConnect: () -> Unit,
    val onAllow: () -> Unit,
    val onConnectAgain: () -> Unit,
    val onSyncNow: () -> Unit,
    val onDisconnect: () -> Unit,
)

/** Not connected: what the server is and the ways to connect. Connected: how it's going, and what to do. */
@Composable
private fun ServerContent(
    state: ServerUiState,
    entry: ConnectEntry,
    today: LocalDate,
    shutOut: Boolean,
    actions: ServerActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LioraScaffold(
        modifier = modifier,
        topBar = {
            LioraTopAppBar(
                title = stringResource(Res.string.sync_server_title),
                navigationIcon = { BackButton(onClick = onBack) },
            )
        },
    ) { padding ->
        val sync = state.sync ?: return@LioraScaffold
        if (sync.account == null || state.connect.again) {
            ServerConnect(
                state = state.connect,
                entry = entry,
                actions = actions,
                bars = padding,
            )
        } else {
            ConnectedStore(
                store = SyncStore.HomeServer,
                sync = sync,
                today = today,
                onSyncNow = actions.onSyncNow,
                onDisconnect = actions.onDisconnect,
                bars = padding,
            ) {
                sync.problem?.let { problem ->
                    ServerProblem(
                        problem = problem,
                        shutOut = shutOut,
                        onAllow = actions.onAllow,
                        onConnectAgain = actions.onConnectAgain,
                    )
                }
                Text(
                    text = stringResource(Res.string.sync_server_backups),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/** What went wrong with syncing. [shutOut] is when Android keeps Liora out of the home network. */
@Composable
private fun ServerProblem(
    problem: SyncProblem,
    shutOut: Boolean,
    onAllow: () -> Unit,
    onConnectAgain: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        problem == SyncProblem.Unreachable && shutOut -> {
            ProblemCard(stringResource(Res.string.sync_server_not_allowed), serious = true, modifier = modifier) {
                LioraButton(onClick = onAllow) { Text(stringResource(Res.string.sync_server_allow)) }
            }
        }

        problem == SyncProblem.SignInNeeded -> {
            ProblemCard(stringResource(problem.text(SyncStore.HomeServer)), serious = true, modifier = modifier) {
                LioraButton(onClick = onConnectAgain) { Text(stringResource(Res.string.sync_server_reconnect)) }
            }
        }

        else -> {
            ProblemCard(
                text = stringResource(problem.text(SyncStore.HomeServer)),
                // Away from home that's how it should be.
                serious = problem != SyncProblem.Unreachable,
                modifier = modifier,
            )
        }
    }
}
