package app.liora.feature.settings.copies

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.liora.core.data.backup.DatedCopy
import app.liora.core.data.backup.WentBack
import app.liora.core.designsystem.component.BackButton
import app.liora.core.designsystem.component.EmptyState
import app.liora.core.designsystem.component.LioraButton
import app.liora.core.designsystem.component.LioraCard
import app.liora.core.designsystem.component.LioraScaffold
import app.liora.core.designsystem.component.LioraSnackbarHost
import app.liora.core.designsystem.component.LioraTopAppBar
import app.liora.core.designsystem.component.SectionHeader
import app.liora.core.designsystem.glass.GlassDefaults
import app.liora.core.designsystem.glass.LocalGlassBackdrop
import app.liora.core.designsystem.glass.glass
import app.liora.core.designsystem.illustration.Illustration
import app.liora.core.designsystem.layout.readableWidth
import app.liora.core.designsystem.theme.LioraTheme
import app.liora.core.designsystem.util.rememberDateFormatter
import app.liora.feature.settings.resources.Res
import app.liora.feature.settings.resources.backup_workouts
import app.liora.feature.settings.resources.copies_empty_body
import app.liora.feature.settings.resources.copies_empty_title
import app.liora.feature.settings.resources.copies_failed_title
import app.liora.feature.settings.resources.copies_intro
import app.liora.feature.settings.resources.copies_retry
import app.liora.feature.settings.resources.copies_title
import app.liora.feature.settings.resources.goback_undo_confirm
import app.liora.feature.settings.resources.wentback_at
import app.liora.feature.settings.resources.wentback_title
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.yearMonth
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun CopiesScreen(
    viewModel: CopiesViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    CopiesContent(
        state = uiState,
        today = viewModel.today(),
        snackbar = snackbar,
        onBack = onBack,
        onRetry = viewModel::load,
        onOpen = viewModel::look,
        onUndo = viewModel::lookBefore,
        modifier = modifier,
    )
    GoBackHost(
        state = uiState.goBack,
        snackbar = snackbar,
        onGoBack = viewModel::goBack,
        onDismiss = viewModel::dismiss,
        onClearMessage = viewModel::messageShown,
    )
}

/** The copies by month, newest first, under what's left to undo. */
@Composable
private fun CopiesContent(
    state: CopiesUiState,
    today: LocalDate,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpen: (DatedCopy) -> Unit,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val list = rememberLazyListState()
    // The list keeps its place, so the way to undo would appear out of sight above it.
    LaunchedEffect(state.wentBack) { if (state.wentBack != null) list.animateScrollToItem(0) }
    LioraScaffold(
        modifier = modifier,
        topBar = {
            LioraTopAppBar(
                title = stringResource(Res.string.copies_title),
                navigationIcon = { BackButton(onClick = onBack) },
            )
        },
        snackbarHost = { LioraSnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            state = list,
            modifier = Modifier.readableWidth(),
            contentPadding =
                PaddingValues(
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 32.dp,
                ),
        ) {
            state.wentBack?.let { wentBack ->
                item(key = "went-back") {
                    WentBackBanner(
                        wentBack,
                        reading = state.goBack.reading == GoBackFlow.BEFORE,
                        onUndo = onUndo,
                        modifier = Modifier.animateItem().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            when {
                state.problem != null -> {
                    item(key = "problem") {
                        EmptyState(
                            illustration = Illustration.Search,
                            title = stringResource(Res.string.copies_failed_title),
                            body = stringResource(state.problem.text()),
                            action = {
                                LioraButton(onClick = onRetry) { Text(stringResource(Res.string.copies_retry)) }
                            },
                        )
                    }
                }

                state.copies == null -> {
                    item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }

                state.copies.isEmpty() -> {
                    item(key = "empty") {
                        EmptyState(
                            illustration = Illustration.Calendar,
                            title = stringResource(Res.string.copies_empty_title),
                            body = stringResource(Res.string.copies_empty_body),
                        )
                    }
                }

                else -> {
                    copies(state.copies, state.goBack.reading, today, onOpen)
                }
            }
        }
    }
}

private fun LazyListScope.copies(
    copies: List<DatedCopy>,
    reading: String?,
    today: LocalDate,
    onOpen: (DatedCopy) -> Unit,
) {
    item(key = "intro") {
        Text(
            text = stringResource(Res.string.copies_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
    }
    val zone = TimeZone.currentSystemDefault()
    val byMonth = copies.map { it to it.madeAt.toLocalDateTime(zone) }.groupBy { (_, made) -> made.date.yearMonth }
    byMonth.forEach { (month, inMonth) ->
        item(key = month.toString()) {
            Column {
                SectionHeader(rememberDateFormatter().month(month))
                LioraCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    inMonth.forEachIndexed { index, (copy, made) ->
                        CopyRow(
                            copy = copy,
                            made = made,
                            today = today,
                            stop = Stop(copy == copies.first(), above = index > 0, below = index < inMonth.lastIndex),
                            reading = reading == copy.id,
                            enabled = reading == null,
                            onClick = { onOpen(copy) },
                        )
                    }
                }
            }
        }
    }
}

/** A copy's stop on the line that runs back through its month: the [newest] is filled. */
private class Stop(
    val newest: Boolean,
    val above: Boolean,
    val below: Boolean,
)

/** A day to go back to: when its copy was made, and how many workouts are in it. */
@Composable
private fun CopyRow(
    copy: DatedCopy,
    made: LocalDateTime,
    today: LocalDate,
    stop: Stop,
    reading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .drawBehind { draw(stop, accent) }
                .heightIn(min = 68.dp)
                .padding(start = 52.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(copyDayText(made.date, today), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = rememberDateFormatter().time(made.time),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (reading) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        } else {
            Text(
                text = pluralStringResource(Res.plurals.backup_workouts, copy.counts.workouts, copy.counts.workouts),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun DrawScope.draw(
    stop: Stop,
    accent: Color,
) {
    val radius = 6.dp.toPx()
    val width = 2.dp.toPx()
    val fromStart = 26.dp.toPx()
    val at = Offset(if (layoutDirection == LayoutDirection.Ltr) fromStart else size.width - fromStart, center.y)
    val line = accent.copy(alpha = LINE_ALPHA)
    if (stop.above) drawLine(line, at.copy(y = 0f), at.copy(y = at.y - radius), width)
    if (stop.below) drawLine(line, at.copy(y = at.y + radius), at.copy(y = size.height), width)
    if (stop.newest) {
        drawCircle(accent, radius, at)
    } else {
        drawCircle(accent, radius - width / 2, at, style = Stroke(width))
    }
}

/** Where the last going back went, on the accent's glass, with the way to undo it. */
@Composable
private fun WentBackBanner(
    wentBack: WentBack,
    reading: Boolean,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val glass = LioraTheme.glass
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    val onBanner = if (glass.enabled) glass.onAccent else colors.onPrimaryContainer
    val dates = rememberDateFormatter()
    val zone = TimeZone.currentSystemDefault()
    val at = wentBack.at.toLocalDateTime(zone)
    val to = wentBack.to.toLocalDateTime(zone)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .then(
                    if (glass.enabled) {
                        Modifier.glass(LocalGlassBackdrop.current, shape, GlassDefaults.accent())
                    } else {
                        Modifier.background(colors.primaryContainer, shape)
                    },
                ).padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(Res.string.wentback_title, dates.mediumDate(to.date)),
                style = MaterialTheme.typography.titleMedium,
                color = onBanner,
            )
            Text(
                text = stringResource(Res.string.wentback_at, dates.shortDate(at.date), dates.time(at.time)),
                style = MaterialTheme.typography.bodyMedium,
                color = onBanner.copy(alpha = BODY_ALPHA),
            )
        }
        TextButton(
            onClick = onUndo,
            enabled = !reading,
            colors =
                ButtonDefaults.textButtonColors(
                    contentColor = onBanner,
                    disabledContentColor = onBanner.copy(alpha = BODY_ALPHA),
                ),
        ) { Text(stringResource(Res.string.goback_undo_confirm)) }
    }
}

private const val LINE_ALPHA = 0.35f
private const val BODY_ALPHA = 0.8f
