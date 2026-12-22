package app.liora.feature.settings.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.liora.core.data.sync.SyncProblem
import app.liora.core.data.sync.SyncState
import app.liora.core.designsystem.component.LioraAlertDialog
import app.liora.core.designsystem.component.LioraButton
import app.liora.core.designsystem.component.LioraCard
import app.liora.core.designsystem.component.LioraCardDefaults
import app.liora.core.designsystem.layout.readableWidth
import app.liora.core.model.SyncStore
import app.liora.feature.settings.resources.Res
import app.liora.feature.settings.resources.dialog_cancel
import app.liora.feature.settings.resources.sync_disconnect
import app.liora.feature.settings.resources.sync_disconnect_confirm
import app.liora.feature.settings.resources.sync_disconnect_question
import app.liora.feature.settings.resources.sync_last
import app.liora.feature.settings.resources.sync_now
import app.liora.feature.settings.resources.sync_row_running
import app.liora.feature.settings.resources.sync_waiting
import app.liora.feature.settings.resources.sync_when
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A store Liora syncs with: how it's going, then what's particular to it ([content]), and what to do. It scrolls
 * under the bars, whose room is [bars].
 */
@Composable
internal fun ConnectedStore(
    store: SyncStore,
    sync: SyncState,
    today: LocalDate,
    onSyncNow: () -> Unit,
    onDisconnect: () -> Unit,
    bars: PaddingValues,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    var confirmingDisconnect by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier =
            modifier
                .readableWidth()
                .verticalScroll(rememberScrollState())
                .padding(bars)
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Progress(store, sync, today)
        content()
        Text(
            text = stringResource(Res.string.sync_when),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Until the store lets this phone in again, syncing gets nowhere: signing in is the button to press.
            if (sync.problem != SyncProblem.SignInNeeded) {
                LioraButton(onClick = onSyncNow, enabled = !sync.running) { Text(stringResource(Res.string.sync_now)) }
            }
            TextButton(onClick = { confirmingDisconnect = true }) {
                Text(stringResource(Res.string.sync_disconnect))
            }
        }
    }
    if (confirmingDisconnect) {
        DisconnectDialog(
            store = store,
            onConfirm = {
                confirmingDisconnect = false
                onDisconnect()
            },
            onDismiss = { confirmingDisconnect = false },
        )
    }
}

/** Where it syncs, when it last did, what's still waiting here, and the room it all takes there. */
@Composable
private fun Progress(
    store: SyncStore,
    sync: SyncState,
    today: LocalDate,
    modifier: Modifier = Modifier,
) {
    val words = store.words
    LioraCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 4.dp)) {
            ListItem(
                headlineContent = { Text(stringResource(words.account)) },
                supportingContent = { Text(sync.account.orEmpty()) },
                colors = LioraCardDefaults.listItemColors(),
            )
            ListItem(
                headlineContent = { Text(stringResource(Res.string.sync_last)) },
                supportingContent = {
                    Text(
                        if (sync.running) {
                            stringResource(Res.string.sync_row_running)
                        } else {
                            lastSyncedText(sync, today)
                        },
                    )
                },
                trailingContent =
                    if (sync.running) {
                        { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
                    } else {
                        null
                    },
                colors = LioraCardDefaults.listItemColors(),
            )
            // Before the first sync, "everything is there" would only mean there's nothing here.
            if (sync.pending > 0 || sync.lastSynced != null) Pending(words, sync.pending)
            sync.usedBytes?.let { bytes ->
                ListItem(
                    headlineContent = { Text(stringResource(words.space)) },
                    supportingContent = { Text(storageText(bytes)) },
                    colors = LioraCardDefaults.listItemColors(),
                )
            }
        }
    }
}

/** How many changes here the store hasn't got yet, or that it has everything. */
@Composable
private fun Pending(
    words: StoreWords,
    pending: Int,
    modifier: Modifier = Modifier,
) {
    ListItem(
        headlineContent = {
            Text(
                if (pending == 0) {
                    stringResource(words.allIn)
                } else {
                    pluralStringResource(Res.plurals.sync_waiting, pending, pending)
                },
            )
        },
        supportingContent =
            if (pending == 0) null else ({ Text(pluralStringResource(words.waitingBody, pending)) }),
        colors = LioraCardDefaults.listItemColors(),
        modifier = modifier,
    )
}

/** What went wrong, and under it the button that does something about it, if there is one ([action]). */
@Composable
internal fun ProblemCard(
    text: String,
    serious: Boolean,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
) {
    LioraCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color =
                    if (serious) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            action()
        }
    }
}

@Composable
private fun DisconnectDialog(
    store: SyncStore,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    LioraAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.sync_disconnect_question)) },
        text = { Text(stringResource(store.words.disconnectBody)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(Res.string.sync_disconnect_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.dialog_cancel)) }
        },
    )
}
