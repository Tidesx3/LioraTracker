package app.liora.feature.logger

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.liora.core.designsystem.theme.tabularNumbers
import app.liora.core.designsystem.util.rememberNumberFormatter
import app.liora.core.model.RepRange
import app.liora.core.ui.repsLabel
import app.liora.core.ui.repsText
import app.liora.feature.logger.resources.Res
import app.liora.feature.logger.resources.cd_rep_goal
import org.jetbrains.compose.resources.stringResource

/** A value of a set to type into. Under its reps, the [range] they aim for. */
@Composable
internal fun ValueCell(
    text: String?,
    placeholder: String?,
    focused: Boolean,
    invalid: Boolean,
    completed: Boolean,
    width: Dp,
    range: RepRange?,
    onClick: () -> Unit,
) {
    val requester = remember { BringIntoViewRequester() }
    // Keep the cell being typed into above the number pad.
    LaunchedEffect(focused) { if (focused) requester.bringIntoView() }
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier =
            Modifier
                .width(width)
                .height(cellHeight())
                .bringIntoViewRequester(requester)
                .testTag(LoggerTags.CELL)
                .semantics { if (focused) selected = true }
                .then(
                    when {
                        invalid -> Modifier.border(2.dp, colors.error, MaterialTheme.shapes.small)
                        focused -> Modifier.border(2.dp, colors.primary, MaterialTheme.shapes.small)
                        else -> Modifier
                    },
                ),
        shape = MaterialTheme.shapes.small,
        color =
            when {
                focused -> colors.primaryContainer
                completed -> colors.surface.copy(alpha = 0f)
                else -> colors.surfaceContainerHighest
            },
    ) {
        val figure = MaterialTheme.typography.bodyLarge.tabularNumbers()
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(
                text = text ?: placeholder ?: "",
                style = if (range == null) figure else figure.copy(lineHeight = figure.fontSize * TIGHT_LINE),
                color = if (text != null) colors.onSurface else colors.onSurfaceVariant.copy(alpha = PLACEHOLDER_ALPHA),
                maxLines = 1,
            )
            range?.let { RepGoal(it) }
        }
    }
}

/** The rep range a set aims for, small under its reps; read out as a goal, after the reps themselves. */
@Composable
private fun RepGoal(range: RepRange) {
    val style = MaterialTheme.typography.labelSmall
    val described = stringResource(Res.string.cd_rep_goal, repsLabel(range))
    Text(
        text = repsText(range, rememberNumberFormatter()),
        style = style.tabularNumbers().copy(lineHeight = style.fontSize * TIGHT_LINE),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.clearAndSetSemantics { this.text = AnnotatedString(described) },
    )
}

private val CellHeight = 40.dp

/** What a cell keeps free around its two lines. */
private val CellPadding = 6.dp

/** How tall a cell is: room for a figure and the range under it. It grows only with the phone's large text. */
@Composable
internal fun cellHeight(): Dp {
    val type = MaterialTheme.typography
    return with(LocalDensity.current) {
        val lines = (type.bodyLarge.fontSize.toDp() + type.labelSmall.fontSize.toDp()) * TIGHT_LINE
        maxOf(CellHeight, lines + CellPadding)
    }
}

/** Lines close together, so a figure and what it aims for fit into a cell. */
private const val TIGHT_LINE = 1.15f
private const val PLACEHOLDER_ALPHA = 0.6f
