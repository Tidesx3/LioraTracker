package app.liora.feature.settings.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.liora.core.data.sync.SyncState
import app.liora.core.designsystem.component.BackButton
import app.liora.core.designsystem.component.EmptyState
import app.liora.core.designsystem.component.LioraButton
import app.liora.core.designsystem.component.LioraCard
import app.liora.core.designsystem.component.LioraCardDefaults
import app.liora.core.designsystem.component.LioraScaffold
import app.liora.core.designsystem.component.LioraTopAppBar
import app.liora.core.designsystem.icon.LioraIcons
import app.liora.core.designsystem.illustration.Illustration
import app.liora.core.designsystem.layout.readableWidth
import app.liora.core.model.SyncStore
import app.liora.feature.settings.resources.Res
import app.liora.feature.settings.resources.sync_none_body
import app.liora.feature.settings.resources.sync_none_title
import app.liora.feature.settings.resources.sync_now
import app.liora.feature.settings.resources.sync_title
import app.liora.feature.settings.resources.sync_when
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SyncScreen(
    viewModel: SyncViewModel,
    onBack: () -> Unit,
    onOpen: (SyncStore) -> Unit,
    modifier: Modifier = Modifier,
) {
    val stores by viewModel.stores.collectAsStateWithLifecycle()
    SyncContent(
        stores = stores,
        today = viewModel.today(),
        onBack = onBack,
        onOpen = onOpen,
        onSyncNow = viewModel::syncNow,
        modifier = modifier,
    )
}

/** Each place Liora can sync with, how it's going there, and the way to its page. */
@Composable
private fun SyncContent(
    stores: SyncStores?,
    today: LocalDate,
    onBack: () -> Unit,
    onOpen: (SyncStore) -> Unit,
    onSyncNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LioraScaffold(
        modifier = modifier,
        topBar = {
            LioraTopAppBar(
                title = stringResource(Res.string.sync_title),
                navigationIcon = { BackButton(onClick = onBack) },
            )
        },
    ) { padding ->
        if (stores == null) return@LioraScaffold
        val connected = stores.connected
        Column(
            modifier =
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .readableWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (connected.isEmpty()) {
                EmptyState(
                    illustration = Illustration.Sync,
                    title = stringResource(Res.string.sync_none_title),
                    body = stringResource(Res.string.sync_none_body),
                )
            }
            for ((store, state) in stores.all) StoreCard(store, state, today, onClick = { onOpen(store) })
            if (connected.isNotEmpty()) {
                Text(
                    text = stringResource(Res.string.sync_when),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                LioraButton(onClick = onSyncNow, enabled = connected.values.none { it.running }) {
                    Text(stringResource(Res.string.sync_now))
                }
            }
        }
    }
}

/** A place to sync with: what it is while it's off, and how it's going once it's on. */
@Composable
private fun StoreCard(
    store: SyncStore,
    state: SyncState,
    today: LocalDate,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LioraCard(modifier.fillMaxWidth(), onClick = onClick) {
        ListItem(
            leadingContent = {
                Icon(
                    painter =
                        painterResource(
                            when (store) {
                                SyncStore.HomeServer -> LioraIcons.Server
                                SyncStore.GoogleDrive -> LioraIcons.Cloud
                            },
                        ),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            headlineContent = { Text(stringResource(store.words.name)) },
            supportingContent = {
                Text(
                    text =
                        if (state.account == null) {
                            stringResource(store.words.pitch)
                        } else {
                            syncStatusText(store, state, today)
                        },
                    color =
                        if (state.needsYou) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                )
            },
            trailingContent = { Icon(painterResource(LioraIcons.ChevronRight), contentDescription = null) },
            colors = LioraCardDefaults.listItemColors(),
        )
    }
}
