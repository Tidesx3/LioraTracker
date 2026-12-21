package app.liora.feature.walkthrough

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.liora.core.designsystem.component.LioraCard
import app.liora.core.designsystem.component.LioraTonalButton
import app.liora.core.designsystem.icon.LioraIcons
import app.liora.core.designsystem.theme.LioraTheme
import app.liora.feature.walkthrough.resources.Res
import app.liora.feature.walkthrough.resources.data_connect
import app.liora.feature.walkthrough.resources.data_connected
import app.liora.feature.walkthrough.resources.data_failed
import app.liora.feature.walkthrough.resources.data_import
import app.liora.feature.walkthrough.resources.data_newer_backup
import app.liora.feature.walkthrough.resources.data_not_a_backup
import app.liora.feature.walkthrough.resources.data_nothing_new
import app.liora.feature.walkthrough.resources.data_read_failed
import app.liora.feature.walkthrough.resources.data_restore
import app.liora.feature.walkthrough.resources.data_restored
import app.liora.feature.walkthrough.resources.data_restoring
import app.liora.feature.walkthrough.resources.data_second_phone
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Google Drive sync, as Settings › Sync offers it, and the ways in for a history kept elsewhere: a Liora
 * backup, or a Hevy or Strong export.
 */
@Composable
internal fun DataOffer(
    state: WalkthroughUiState,
    connection: Connection,
    actions: WalkthroughActions,
    alignment: Alignment.Horizontal,
    align: TextAlign,
) {
    Column(
        Modifier.padding(top = 8.dp),
        horizontalAlignment = alignment,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val account = state.syncAccount
        if (account == null) {
            LioraTonalButton(onClick = actions.onConnect, enabled = !connection.connecting) {
                Text(stringResource(Res.string.data_connect))
            }
            val colors = MaterialTheme.colorScheme
            Text(
                text = stringResource(if (connection.failed) Res.string.data_failed else Res.string.data_second_phone),
                style = MaterialTheme.typography.bodyMedium,
                color = if (connection.failed) colors.error else colors.onSurfaceVariant,
                textAlign = align,
            )
        } else {
            DoneCard(stringResource(Res.string.data_connected, account))
        }
        RestoreOffer(state.restore, actions.onRestore, alignment, align)
        TextButton(onClick = actions.onImport) {
            Text(stringResource(Res.string.data_import))
        }
    }
}

/** Restoring a Liora backup: the button, then how it went. */
@Composable
private fun RestoreOffer(
    restore: RestoreState?,
    onRestore: () -> Unit,
    alignment: Alignment.Horizontal,
    align: TextAlign,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = alignment, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (restore) {
            RestoreState.Restored -> {
                DoneCard(stringResource(Res.string.data_restored))
            }

            RestoreState.NothingNew -> {
                DoneCard(stringResource(Res.string.data_nothing_new))
            }

            else -> {
                val restoring = restore == RestoreState.Restoring
                TextButton(onClick = onRestore, enabled = !restoring) {
                    Text(stringResource(if (restoring) Res.string.data_restoring else Res.string.data_restore))
                }
                restore?.failure()?.let { message ->
                    Text(
                        text = stringResource(message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = align,
                    )
                }
            }
        }
    }
}

private fun RestoreState.failure(): StringResource? =
    when (this) {
        RestoreState.ReadFailed -> Res.string.data_read_failed
        RestoreState.NotABackup -> Res.string.data_not_a_backup
        RestoreState.NewerBackup -> Res.string.data_newer_backup
        RestoreState.Restoring, RestoreState.Restored, RestoreState.NothingNew -> null
    }

/** Something on the last page that's done: a check and what it was. */
@Composable
private fun DoneCard(
    text: String,
    modifier: Modifier = Modifier,
) {
    LioraCard(modifier = modifier) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(LioraIcons.Check),
                contentDescription = null,
                tint = LioraTheme.colors.completed,
            )
            Text(text = text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
