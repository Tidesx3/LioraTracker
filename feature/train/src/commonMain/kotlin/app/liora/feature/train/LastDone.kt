package app.liora.feature.train

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.liora.core.designsystem.icon.LioraIcons
import app.liora.core.designsystem.util.rememberDateFormatter
import app.liora.feature.train.resources.Res
import app.liora.feature.train.resources.train_last_done_date
import app.liora.feature.train.resources.train_last_done_days
import app.liora.feature.train.resources.train_last_done_today
import app.liora.feature.train.resources.train_last_done_yesterday
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The day a routine was last trained, seen from [today], both where the user is. */
data class LastDone(
    val day: LocalDate,
    val today: LocalDate,
) {
    /** 0 for today; a workout dated ahead of the phone's clock counts as today. */
    val daysAgo: Int get() = day.daysUntil(today).coerceAtLeast(0)
}

/** When the routine was last trained: in days this past week, by its date before that. */
@Composable
internal fun LastDoneLine(
    lastDone: LastDone,
    modifier: Modifier = Modifier,
) {
    val dates = rememberDateFormatter()
    val days = lastDone.daysAgo
    val text =
        when {
            days == 0 -> {
                stringResource(Res.string.train_last_done_today)
            }

            days == 1 -> {
                stringResource(Res.string.train_last_done_yesterday)
            }

            days < DAYS_IN_A_WEEK -> {
                pluralStringResource(Res.plurals.train_last_done_days, days, days)
            }

            else -> {
                val day = lastDone.day
                val date = if (day.year == lastDone.today.year) dates.dayAndMonth(day) else dates.mediumDate(day)
                stringResource(Res.string.train_last_done_date, date)
            }
        }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painterResource(LioraIcons.History),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private const val DAYS_IN_A_WEEK = 7
