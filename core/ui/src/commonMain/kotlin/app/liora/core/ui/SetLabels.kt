package app.liora.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.liora.core.designsystem.component.LioraDropdownMenu
import app.liora.core.designsystem.theme.LioraTheme
import app.liora.core.designsystem.util.NumberFormatter
import app.liora.core.designsystem.util.formatAsClock
import app.liora.core.designsystem.util.rememberNumberFormatter
import app.liora.core.model.Mass
import app.liora.core.model.RepRange
import app.liora.core.model.SetType
import app.liora.core.model.TrackingType
import app.liora.core.ui.resources.Res
import app.liora.core.ui.resources.reps_count
import app.liora.core.ui.resources.set_badge_drop
import app.liora.core.ui.resources.set_badge_failure
import app.liora.core.ui.resources.set_badge_warmup
import app.liora.core.ui.resources.set_rpe
import app.liora.core.ui.resources.set_type_drop
import app.liora.core.ui.resources.set_type_failure
import app.liora.core.ui.resources.set_type_normal
import app.liora.core.ui.resources.set_type_warmup
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration

val SetType.label: StringResource
    get() =
        when (this) {
            SetType.Warmup -> Res.string.set_type_warmup
            SetType.Normal -> Res.string.set_type_normal
            SetType.Drop -> Res.string.set_type_drop
            SetType.Failure -> Res.string.set_type_failure
        }

/** Numbers for the badges of a list of sets: normal sets count 1, 2, 3…; the others get 0 (they show a letter). */
fun setNumbers(types: List<SetType>): List<Int> {
    var count = 0
    return types.map { if (it == SetType.Normal) ++count else 0 }
}

/**
 * A set's badge: its number for normal sets, W, D or F otherwise, colored by type so warm-ups and
 * drop sets stand out in a long list.
 */
@Composable
fun SetTypeBadge(
    type: SetType,
    number: Int,
    modifier: Modifier = Modifier,
) {
    val color =
        when (type) {
            SetType.Warmup -> LioraTheme.colors.warmupSet
            SetType.Drop -> LioraTheme.colors.dropSet
            SetType.Failure -> LioraTheme.colors.failureSet
            SetType.Normal -> MaterialTheme.colorScheme.onSurface
        }
    val text =
        when (type) {
            SetType.Normal -> number.toString()
            SetType.Warmup -> stringResource(Res.string.set_badge_warmup)
            SetType.Drop -> stringResource(Res.string.set_badge_drop)
            SetType.Failure -> stringResource(Res.string.set_badge_failure)
        }
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color =
            if (type ==
                SetType.Normal
            ) {
                MaterialTheme.colorScheme.surfaceContainerHighest
            } else {
                color.copy(alpha = 0.16f)
            },
        contentColor = color,
    ) {
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            Text(text = text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** A [SetTypeBadge] that opens a menu to change the set's type. */
@Composable
fun SetTypeMenu(
    type: SetType,
    number: Int,
    onPick: (SetType) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        SetTypeBadge(type, number, Modifier.clickable { expanded = true })
        LioraDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            SetType.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.label)) },
                    onClick = {
                        expanded = false
                        onPick(option)
                    },
                )
            }
        }
    }
}

/** Reps as numbers alone: "8–12", or "8" when it's no range. */
fun repsText(
    reps: RepRange,
    numbers: NumberFormatter,
): String = if (reps.isRange) "${numbers.format(reps.min)}–${numbers.format(reps.max)}" else numbers.format(reps.min)

/** Reps in words: "8–12 reps". */
@Composable
fun repsLabel(reps: RepRange): String =
    pluralStringResource(Res.plurals.reps_count, reps.max, repsText(reps, rememberNumberFormatter()))

/**
 * A set's targets or values in the columns its tracking type uses, in the chosen units: "80 kg × 8–12",
 * "12 reps", "2,5 km · 10:00", and with [rpe] "80 kg × 8 · RPE 8,5". Numbers follow the locale.
 */
@Composable
fun setSummary(
    trackingType: TrackingType,
    weight: Mass?,
    reps: RepRange?,
    duration: Duration?,
    distanceMeters: Double?,
    rpe: Double? = null,
): String {
    val numbers = rememberNumberFormatter()
    val weightText = weight?.takeIf { trackingType.usesWeight }?.let { weightText(it) }
    val repsText =
        reps?.takeIf { trackingType.usesReps }?.let {
            repsText(it, numbers)
        }
    val distanceText = distanceMeters?.takeIf { trackingType.usesDistance }?.let { distanceText(it, trackingType) }
    val durationText = duration?.takeIf { trackingType.usesDuration }?.formatAsClock()
    val values =
        when {
            weightText != null && repsText != null -> "$weightText × $repsText"
            repsText != null && reps != null -> pluralStringResource(Res.plurals.reps_count, reps.max, repsText)
            else -> listOfNotNull(weightText, distanceText, durationText).joinToString(" · ").ifEmpty { "–" }
        }
    val rpeText = rpe?.takeIf { trackingType.usesReps }?.let { stringResource(Res.string.set_rpe, numbers.format(it)) }
    return listOfNotNull(values, rpeText).joinToString(" · ")
}
