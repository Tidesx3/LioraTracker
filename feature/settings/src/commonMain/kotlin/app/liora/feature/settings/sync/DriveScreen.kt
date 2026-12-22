package app.liora.feature.settings.sync

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.liora.core.data.sync.SyncProblem
import app.liora.core.data.sync.SyncState
import app.liora.core.designsystem.component.BackButton
import app.liora.core.designsystem.component.EmptyState
import app.liora.core.designsystem.component.LioraButton
import app.liora.core.designsystem.component.LioraCard
import app.liora.core.designsystem.component.LioraCardDefaults
import app.liora.core.designsystem.component.LioraScaffold
import app.liora.core.designsystem.component.LioraSnackbarHost
import app.liora.core.designsystem.component.LioraTopAppBar
import app.liora.core.designsystem.icon.LioraIcons
import app.liora.core.designsystem.illustration.Illustration
import app.liora.core.designsystem.layout.readableWidth
import app.liora.core.model.SyncStore
import app.liora.core.ui.CloudConnection
import app.liora.core.ui.LocalCloudConsent
import app.liora.feature.settings.resources.Res
import app.liora.feature.settings.resources.copies_row_body
import app.liora.feature.settings.resources.copies_title
import app.liora.feature.settings.resources.sync_account
import app.liora.feature.settings.resources.sync_connect
import app.liora.feature.settings.resources.sync_connect_failed
import app.liora.feature.settings.resources.sync_off_body
import app.liora.feature.settings.resources.sync_off_title
import app.liora.feature.settings.resources.sync_sign_in
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DriveScreen(
    viewModel: DriveViewModel,
    onBack: () -> Unit,
    onOpenCopies: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val consent = LocalCloudConsent.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var connecting by remember { mutableStateOf(false) }
    DriveContent(
        sync = sync,
        today = viewModel.today(),
        connecting = connecting,
        snackbar = snackbar,
        onBack = onBack,
        onConnect = {
            scope.launch {
                connecting = true
                val connection = consent.connect()
                connecting = false
                when (connection) {
                    is CloudConnection.Connected -> viewModel.connected(connection.account)
                    CloudConnection.Declined -> Unit
                    CloudConnection.Failed -> snackbar.showSnackbar(getString(Res.string.sync_connect_failed))
                }
            }
        },
        onSyncNow = viewModel::syncNow,
        onDisconnect = viewModel::disconnect,
        onOpenCopies = onOpenCopies,
        modifier = modifier,
    )
}

/** Sync off: what it does and a button to connect. On: where it syncs, how it's going, and what to do. */
@Composable
private fun DriveContent(
    sync: SyncState?,
    today: LocalDate,
    connecting: Boolean,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onConnect: () -> Unit,
    onSyncNow: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenCopies: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LioraScaffold(
        modifier = modifier,
        topBar = {
            LioraTopAppBar(
                title = stringResource(Res.string.sync_account),
                navigationIcon = { BackButton(onClick = onBack) },
            )
        },
        snackbarHost = { LioraSnackbarHost(snackbar) },
    ) { padding ->
        if (sync == null) return@LioraScaffold
        if (sync.account == null) {
            EmptyState(
                illustration = Illustration.Sync,
                title = stringResource(Res.string.sync_off_title),
                body = stringResource(Res.string.sync_off_body),
                modifier = Modifier.padding(padding).readableWidth(),
                action = {
                    LioraButton(onClick = onConnect, enabled = !connecting) {
                        Text(stringResource(Res.string.sync_connect))
                    }
                },
            )
        } else {
            ConnectedStore(
                store = SyncStore.GoogleDrive,
                sync = sync,
                today = today,
                onSyncNow = onSyncNow,
                onDisconnect = onDisconnect,
                bars = padding,
            ) {
                sync.problem?.let { problem ->
                    ProblemCard(
                        text = stringResource(problem.text(SyncStore.GoogleDrive)),
                        // A busy Drive passes on its own.
                        serious = problem != SyncProblem.Unreachable,
                    ) {
                        if (problem == SyncProblem.SignInNeeded) {
                            LioraButton(onClick = onConnect, enabled = !connecting) {
                                Text(stringResource(Res.string.sync_sign_in))
                            }
                        }
                    }
                }
                LioraCard(Modifier.fillMaxWidth(), onClick = onOpenCopies) {
                    ListItem(
                        headlineContent = { Text(stringResource(Res.string.copies_title)) },
                        supportingContent = { Text(stringResource(Res.string.copies_row_body)) },
                        trailingContent = {
                            Icon(painterResource(LioraIcons.ChevronRight), contentDescription = null)
                        },
                        colors = LioraCardDefaults.listItemColors(),
                    )
                }
            }
        }
    }
}
