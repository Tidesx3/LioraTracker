package app.liora.feature.settings.copies

import androidx.compose.runtime.Composable
import app.liora.core.data.backup.CopyPart
import app.liora.core.designsystem.icon.LioraIcons
import app.liora.core.designsystem.util.rememberDateFormatter
import app.liora.feature.settings.resources.Res
import app.liora.feature.settings.resources.copies_today
import app.liora.feature.settings.resources.copies_yesterday
import app.liora.feature.settings.resources.copy_problem_damaged
import app.liora.feature.settings.resources.copy_problem_gone
import app.liora.feature.settings.resources.copy_problem_unreachable
import app.liora.feature.settings.resources.message_newer_backup
import app.liora.feature.settings.resources.message_read_failed
import app.liora.feature.settings.resources.part_exercises
import app.liora.feature.settings.resources.part_folders
import app.liora.feature.settings.resources.part_gyms
import app.liora.feature.settings.resources.part_measurements
import app.liora.feature.settings.resources.part_photos
import app.liora.feature.settings.resources.part_routines
import app.liora.feature.settings.resources.part_settings
import app.liora.feature.settings.resources.part_workouts
import app.liora.feature.settings.resources.sync_problem_sign_in
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal fun CopyPart.label(): StringResource =
    when (this) {
        CopyPart.Workouts -> Res.string.part_workouts
        CopyPart.Routines -> Res.string.part_routines
        CopyPart.Folders -> Res.string.part_folders
        CopyPart.Exercises -> Res.string.part_exercises
        CopyPart.Measurements -> Res.string.part_measurements
        CopyPart.Photos -> Res.string.part_photos
        CopyPart.Gyms -> Res.string.part_gyms
        CopyPart.Settings -> Res.string.part_settings
    }

internal fun CopyPart.icon(): DrawableResource =
    when (this) {
        CopyPart.Workouts -> LioraIcons.History
        CopyPart.Routines -> LioraIcons.Train
        CopyPart.Folders -> LioraIcons.Folder
        CopyPart.Exercises -> LioraIcons.Exercises
        CopyPart.Measurements -> LioraIcons.Body
        CopyPart.Photos -> LioraIcons.Photos
        CopyPart.Gyms -> LioraIcons.Exercise
        CopyPart.Settings -> LioraIcons.Settings
    }

internal fun CopyProblem.text(): StringResource =
    when (this) {
        CopyProblem.Unreachable -> Res.string.copy_problem_unreachable
        CopyProblem.SignInNeeded -> Res.string.sync_problem_sign_in
        CopyProblem.Gone -> Res.string.copy_problem_gone
        CopyProblem.Damaged -> Res.string.copy_problem_damaged
        CopyProblem.NewerApp -> Res.string.message_newer_backup
        CopyProblem.FileUnreadable -> Res.string.message_read_failed
    }

/** "Today", "Yesterday", or the day: "Sat, Dec 12". */
@Composable
internal fun copyDayText(
    date: LocalDate,
    today: LocalDate,
): String =
    when (date) {
        today -> stringResource(Res.string.copies_today)
        today.minus(1, DateTimeUnit.DAY) -> stringResource(Res.string.copies_yesterday)
        else -> rememberDateFormatter().shortDate(date)
    }
