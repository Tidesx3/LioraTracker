package app.liora.feature.settings.copies

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.liora.core.data.backup.EarlierCopy
import app.liora.core.data.backup.PartChanges
import app.liora.core.designsystem.component.LioraBottomSheet
import app.liora.core.designsystem.component.LioraButton
import app.liora.core.designsystem.component.LioraStatusChip
import app.liora.core.designsystem.component.Stat
import app.liora.core.designsystem.component.StatRow
import app.liora.core.designsystem.util.rememberDateFormatter
import app.liora.core.designsystem.util.rememberNumberFormatter
import app.liora.feature.settings.resources.Res
import app.liora.feature.settings.resources.dialog_cancel
import app.liora.feature.settings.resources.goback_back
import app.liora.feature.settings.resources.goback_changed
import app.liora.feature.settings.resources.goback_changes
import app.liora.feature.settings.resources.goback_close
import app.liora.feature.settings.resources.goback_confirm
import app.liora.feature.settings.resources.goback_deleted
import app.liora.feature.settings.resources.goback_same
import app.liora.feature.settings.resources.goback_stays
import app.liora.feature.settings.resources.goback_title
import app.liora.feature.settings.resources.goback_undo_body
import app.liora.feature.settings.resources.goback_undo_confirm
import app.liora.feature.settings.resources.goback_undo_title
import app.liora.feature.settings.resources.message_photos_missing
import app.liora.feature.settings.resources.message_undone
import app.liora.feature.settings.resources.message_went_back
import app.liora.feature.settings.resources.part_measurements
import app.liora.feature.settings.resources.part_routines
import app.liora.feature.settings.resources.part_workouts
import app.liora.feature.settings.resources.restore_made
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The sheet for a copy that was read, and in [snackbar] how going back ended. */
@Composable
internal fun GoBackHost(
    state: GoBackState,
    snackbar: SnackbarHostState,
    onGoBack: () -> Unit,
    onDismiss: () -> Unit,
    onClearMessage: () -> Unit,
) {
    val dates = rememberDateFormatter()
    val clearMessage by rememberUpdatedState(onClearMessage)
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        val text =
            when {
                message is GoBackMessage.Failed -> {
                    getString(message.problem.text())
                }

                message is GoBackMessage.WentBack && message.photosMissing > 0 -> {
                    getPluralString(Res.plurals.message_photos_missing, message.photosMissing, message.photosMissing)
                }

                message is GoBackMessage.WentBack -> {
                    val to = message.to.toLocalDateTime(TimeZone.currentSystemDefault()).date
                    getString(Res.string.message_went_back, dates.mediumDate(to))
                }

                else -> {
                    getString(Res.string.message_undone)
                }
            }
        snackbar.showSnackbar(text)
        clearMessage()
    }
    state.copy?.let { GoBackSheet(it, working = state.working, onGoBack = onGoBack, onDismiss = onDismiss) }
}

/** What a copy holds and what going back to it would change, before doing it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoBackSheet(
    copy: EarlierCopy,
    working: Boolean,
    onGoBack: () -> Unit,
    onDismiss: () -> Unit,
) {
    LioraBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier =
                Modifier
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Heading(copy)
            // Undoing brings back a part of things; how much is in it says nothing.
            if (!copy.undoes) Contents(copy)
            if (copy.changes.isNotEmpty()) Changes(copy.changes)
            if (copy.changes.isNotEmpty() && !copy.undoes) {
                Text(
                    text = stringResource(Res.string.goback_stays),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Buttons(copy, working, onGoBack, onDismiss)
        }
    }
}

@Composable
private fun Heading(
    copy: EarlierCopy,
    modifier: Modifier = Modifier,
) {
    val dates = rememberDateFormatter()
    val made = copy.madeAt.toLocalDateTime(TimeZone.currentSystemDefault())
    val title =
        when {
            copy.changes.isEmpty() -> stringResource(Res.string.goback_same)
            copy.undoes -> stringResource(Res.string.goback_undo_title)
            else -> stringResource(Res.string.goback_title, dates.mediumDate(made.date))
        }
    val body = if (copy.undoes) Res.string.goback_undo_body else Res.string.restore_made
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(
            text = stringResource(body, dates.longDate(made.date), dates.time(made.time)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Contents(
    copy: EarlierCopy,
    modifier: Modifier = Modifier,
) {
    val numbers = rememberNumberFormatter()
    StatRow(modifier) {
        Stat(numbers.format(copy.counts.workouts), stringResource(Res.string.part_workouts), Modifier.weight(1f))
        Stat(numbers.format(copy.counts.routines), stringResource(Res.string.part_routines), Modifier.weight(1f))
        Stat(
            numbers.format(copy.counts.measurements),
            stringResource(Res.string.part_measurements),
            Modifier.weight(1f),
        )
    }
}

/** Each part that changes, with a chip for how many of it change back, come back or are deleted. */
@Composable
private fun Changes(
    changes: List<PartChanges>,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.goback_changes), style = MaterialTheme.typography.titleMedium)
        changes.forEach { change ->
            Row(
                modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(change.part.icon()),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    text = stringResource(change.part.label()),
                    style = MaterialTheme.typography.bodyLarge,
                )
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ChangeChip(Res.plurals.goback_changed, change.changed)
                    ChangeChip(Res.plurals.goback_back, change.back)
                    ChangeChip(Res.plurals.goback_deleted, change.deleted)
                }
            }
        }
    }
}

@Composable
private fun ChangeChip(
    text: PluralStringResource,
    count: Int,
) {
    if (count > 0) LioraStatusChip(label = { Text(pluralStringResource(text, count, count)) })
}

@Composable
private fun Buttons(
    copy: EarlierCopy,
    working: Boolean,
    onGoBack: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Nothing to go back on: there's only looking.
        if (copy.changes.isEmpty()) {
            LioraButton(onClick = onDismiss) { Text(stringResource(Res.string.goback_close)) }
            return@Row
        }
        if (working) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        TextButton(onClick = onDismiss, enabled = !working) { Text(stringResource(Res.string.dialog_cancel)) }
        LioraButton(onClick = onGoBack, enabled = !working) {
            Text(stringResource(if (copy.undoes) Res.string.goback_undo_confirm else Res.string.goback_confirm))
        }
    }
}
