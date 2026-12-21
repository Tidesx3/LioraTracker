package app.liora.feature.train.routine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.liora.core.data.progression.ExerciseProgression
import app.liora.core.designsystem.component.BackButton
import app.liora.core.designsystem.component.LioraBottomBar
import app.liora.core.designsystem.component.LioraButton
import app.liora.core.designsystem.component.LioraCard
import app.liora.core.designsystem.component.LioraDropdownMenu
import app.liora.core.designsystem.component.LioraIconButton
import app.liora.core.designsystem.component.LioraScaffold
import app.liora.core.designsystem.component.LioraTopAppBar
import app.liora.core.designsystem.icon.LioraIcons
import app.liora.core.designsystem.layout.readableWidth
import app.liora.core.designsystem.util.formatAsClock
import app.liora.core.model.Exercise
import app.liora.core.model.RoutineExercise
import app.liora.core.model.TrackingType
import app.liora.core.navigation.LocalPaneRole
import app.liora.core.navigation.PaneRole
import app.liora.core.navigation.SharedKeys
import app.liora.core.navigation.rememberSharedContainer
import app.liora.core.ui.ExerciseNote
import app.liora.core.ui.ExerciseThumbnail
import app.liora.core.ui.NoteKind
import app.liora.core.ui.ProgressionNote
import app.liora.core.ui.SetTypeBadge
import app.liora.core.ui.currentLanguage
import app.liora.core.ui.restLabel
import app.liora.core.ui.setNumbers
import app.liora.core.ui.setSummary
import app.liora.feature.train.resources.Res
import app.liora.feature.train.resources.cd_edit
import app.liora.feature.train.resources.cd_more
import app.liora.feature.train.resources.detail_exercises
import app.liora.feature.train.resources.detail_sets
import app.liora.feature.train.resources.detail_start
import app.liora.feature.train.resources.routine_copy_name
import app.liora.feature.train.resources.routine_delete
import app.liora.feature.train.resources.routine_duplicate
import app.liora.feature.train.resources.routine_move
import app.liora.feature.train.resources.superset
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.seconds

@Composable
internal fun RoutineDetailScreen(
    viewModel: RoutineDetailViewModel,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onOpenLogger: () -> Unit,
    /** An exercise's page, by its catalog id: how it's done, and its history. */
    onOpenExercise: (exerciseId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val language = currentLanguage()
    LaunchedEffect(language) { viewModel.setLanguage(language) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // Deleted (here or elsewhere): leave once the data is gone, never before the write lands.
    val currentOnBack by rememberUpdatedState(onBack)
    LaunchedEffect(uiState) { if (uiState == RoutineDetailUiState.Gone) currentOnBack() }

    val loaded = uiState as? RoutineDetailUiState.Loaded ?: return
    val copyName = stringResource(Res.string.routine_copy_name, loaded.routine.name)
    RoutineDetailContent(
        state = loaded,
        onBack = onBack,
        onEdit = onEdit,
        onStart = { if (viewModel.start()) onOpenLogger() },
        onOpenExercise = onOpenExercise,
        onMenu = { action ->
            when (action) {
                DetailMenuAction.Duplicate -> {
                    viewModel.duplicate(copyName)
                }

                DetailMenuAction.Move -> {
                    viewModel.showDialog(
                        RoutineDialog.MoveRoutine(loaded.routine.id, loaded.routine.folderId),
                    )
                }

                DetailMenuAction.Delete -> {
                    viewModel.showDialog(RoutineDialog.DeleteRoutine(loaded.routine.id))
                }
            }
        },
        modifier = modifier,
    )

    RoutineDialogHost(
        dialog = loaded.dialog,
        folders = loaded.folders,
        actions =
            RoutineDialogActions(
                onMoveRoutine = { _, folderId -> viewModel.moveToFolder(folderId) },
                onDeleteRoutine = { viewModel.delete() },
                onResumeWorkout = {
                    viewModel.dismissDialog()
                    onOpenLogger()
                },
                onDismiss = viewModel::dismissDialog,
            ),
    )
}

private enum class DetailMenuAction { Duplicate, Move, Delete }

@Composable
private fun RoutineDetailContent(
    state: RoutineDetailUiState.Loaded,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onStart: () -> Unit,
    onOpenExercise: (exerciseId: String) -> Unit,
    onMenu: (DetailMenuAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val routine = state.routine
    LioraScaffold(
        // The card it was opened from grows into it.
        modifier = modifier.then(rememberSharedContainer(SharedKeys.routine(routine.id))),
        topBar = {
            LioraTopAppBar(
                title = "",
                // Beside the list there is nothing to go back to; the list is right there.
                navigationIcon = { if (LocalPaneRole.current != PaneRole.Detail) BackButton(onClick = onBack) },
                actions = {
                    LioraIconButton(LioraIcons.Edit, stringResource(Res.string.cd_edit), onEdit)
                    DetailMenu(onMenu)
                },
            )
        },
        bottomBar = {
            LioraBottomBar {
                LioraButton(
                    onClick = onStart,
                    modifier =
                        Modifier
                            .navigationBarsPadding()
                            .readableWidth()
                            .padding(16.dp)
                            .height(52.dp),
                ) {
                    Icon(painterResource(LioraIcons.Play), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.detail_start))
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.readableWidth(),
            contentPadding =
                PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom =
                        padding.calculateBottomPadding() + 16.dp,
                ),
        ) {
            item(key = "header") {
                Column(
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(routine.name, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text =
                            pluralStringResource(
                                Res.plurals.detail_exercises,
                                routine.exercises.size,
                                routine.exercises.size,
                            ) +
                                " · " +
                                routine.exercises.sumOf { it.sets.size }.let {
                                    pluralStringResource(Res.plurals.detail_sets, it, it)
                                },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    routine.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            items(routine.exercises, key = { it.id }) { planned ->
                PlannedExercise(
                    planned = planned,
                    exercise = state.exercises[planned.exerciseId],
                    progression = state.progression[planned.id],
                    onOpen = { onOpenExercise(planned.exerciseId) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/**
 * One exercise of the plan with its sets, on a card that opens the exercise's page; a superset's cards
 * share the accent outline. With [progression], its sets show next time's targets, and why.
 */
@Composable
private fun PlannedExercise(
    planned: RoutineExercise,
    exercise: Exercise?,
    progression: ExerciseProgression?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val trackingType = exercise?.trackingType ?: TrackingType.WeightReps
    LioraCard(
        onClick = onOpen,
        modifier = modifier.fillMaxWidth(),
        border = if (planned.supersetGroup != null) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                exercise?.let { ExerciseThumbnail(it, size = 40.dp, modifier = Modifier.padding(end = 12.dp)) }
                Column {
                    if (planned.supersetGroup != null) SupersetLabel()
                    Text(exercise?.name.orEmpty(), style = MaterialTheme.typography.titleMedium)
                    planned.restSeconds?.let { seconds ->
                        Text(
                            text = restLabel(seconds),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            progression?.let { ProgressionNote(it.target.reason, bigJump = it.bigJump) }
            exercise?.settings?.stickyNote?.let { ExerciseNote(it, NoteKind.Exercise) }
            val numbers = setNumbers(planned.sets.map { it.type })
            planned.sets.forEachIndexed { index, set ->
                // Next time's weight, with the range still the goal.
                val weight =
                    progression
                        ?.target
                        ?.sets
                        ?.getOrNull(index)
                        ?.weight ?: set.weight
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SetTypeBadge(set.type, numbers[index])
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = setSummary(trackingType, weight, set.reps, set.duration, set.distanceMeters),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SupersetLabel(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painterResource(LioraIcons.Superset),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            stringResource(Res.string.superset),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun DetailMenu(
    onMenu: (DetailMenuAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    LioraIconButton(LioraIcons.More, stringResource(Res.string.cd_more), { expanded = true }, modifier)
    LioraDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        listOf(
            DetailMenuAction.Duplicate to Res.string.routine_duplicate,
            DetailMenuAction.Move to Res.string.routine_move,
            DetailMenuAction.Delete to Res.string.routine_delete,
        ).forEach { (action, label) ->
            DropdownMenuItem(
                text = { Text(stringResource(label)) },
                onClick = {
                    expanded = false
                    onMenu(action)
                },
            )
        }
    }
}
