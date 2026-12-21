package app.liora.feature.exercises.picker

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.liora.core.designsystem.component.LioraBottomBar
import app.liora.core.designsystem.component.LioraButton
import app.liora.core.designsystem.component.LioraIconButton
import app.liora.core.designsystem.component.LioraScaffold
import app.liora.core.designsystem.component.LioraTopAppBar
import app.liora.core.designsystem.icon.LioraIcons
import app.liora.core.designsystem.layout.readableWidth
import app.liora.core.model.Exercise
import app.liora.core.ui.currentLanguage
import app.liora.feature.exercises.components.ExerciseRow
import app.liora.feature.exercises.library.ExerciseFilters
import app.liora.feature.exercises.library.FilterEvent
import app.liora.feature.exercises.library.NoResults
import app.liora.feature.exercises.library.SearchField
import app.liora.feature.exercises.resources.Res
import app.liora.feature.exercises.resources.cd_close
import app.liora.feature.exercises.resources.cd_exercise_details
import app.liora.feature.exercises.resources.picker_add
import app.liora.feature.exercises.resources.picker_title
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Where the picker leads besides handing back what was picked. */
internal class ExercisePickerNavigation(
    val onClose: () -> Unit,
    val onDone: (List<String>) -> Unit,
    val onCreateExercise: (name: String) -> Unit,
    /** An exercise's page, to read how it's done before picking it; the picks so far wait. */
    val onOpenExercise: (exerciseId: String) -> Unit,
)

/**
 * Picks exercises for a routine or workout: search in either language, tap to pick (numbers show the
 * order they'll be added in), open one to see how it's done, or create a missing exercise right from
 * the search.
 */
@Composable
internal fun ExercisePickerScreen(
    viewModel: ExercisePickerViewModel,
    multiple: Boolean,
    navigation: ExercisePickerNavigation,
    modifier: Modifier = Modifier,
) {
    val language = currentLanguage()
    LaunchedEffect(language) { viewModel.setLanguage(language) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    ExercisePickerContent(
        query = viewModel.query,
        uiState = uiState,
        onQueryChange = viewModel::onQueryChange,
        onFilterEvent = viewModel::onFilterEvent,
        onToggle = { id -> if (multiple) viewModel.toggle(id) else navigation.onDone(listOf(id)) },
        onOpenExercise = navigation.onOpenExercise,
        onClose = navigation.onClose,
        onDone = { navigation.onDone(uiState.selected) },
        onCreateExercise = { name -> name?.let(navigation.onCreateExercise) },
        modifier = modifier,
    )
}

@Composable
private fun ExercisePickerContent(
    query: String,
    uiState: ExercisePickerUiState,
    onQueryChange: (String) -> Unit,
    onFilterEvent: (FilterEvent) -> Unit,
    onToggle: (String) -> Unit,
    onOpenExercise: (String) -> Unit,
    onClose: () -> Unit,
    onDone: () -> Unit,
    onCreateExercise: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LioraScaffold(
        modifier = modifier,
        topBar = {
            LioraTopAppBar(
                title = stringResource(Res.string.picker_title),
                navigationIcon = { LioraIconButton(LioraIcons.Close, stringResource(Res.string.cd_close), onClose) },
            )
        },
        bottomBar = {
            if (uiState.selected.isNotEmpty()) {
                LioraBottomBar(color = MaterialTheme.colorScheme.surfaceContainer) {
                    LioraButton(
                        onClick = onDone,
                        modifier =
                            Modifier
                                // Above the keyboard while searching, so picking and adding needs no closing it.
                                .navigationBarsPadding()
                                .imePadding()
                                .readableWidth()
                                .padding(16.dp)
                                .height(52.dp),
                    ) {
                        Text(
                            pluralStringResource(Res.plurals.picker_add, uiState.selected.size, uiState.selected.size),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).readableWidth()) {
            SearchField(query = query, onQueryChange = onQueryChange)
            ExerciseFilters(filters = uiState.filters, onFilterEvent = onFilterEvent)
            if (!uiState.loading && uiState.results.isEmpty()) {
                NoResults(query = query, onCreate = onCreateExercise)
            } else {
                // A new search or filter starts at the best match, as in the library.
                val listState = rememberLazyListState()
                LaunchedEffect(query, uiState.filters) { listState.scrollToItem(0) }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = 8.dp, bottom = padding.calculateBottomPadding()),
                ) {
                    items(uiState.results, key = { it.id }) { exercise ->
                        PickerRow(
                            exercise = exercise,
                            order = uiState.selected.indexOf(exercise.id) + 1,
                            onToggle = { onToggle(exercise.id) },
                            onOpen = { onOpenExercise(exercise.id) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * [order] is the 1-based position among the picked exercises, or 0 when not picked. A tap picks; the
 * book opens the exercise's page (muscles, how it's done, history).
 */
@Composable
private fun PickerRow(
    exercise: Exercise,
    order: Int,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ExerciseRow(
        exercise = exercise,
        onClick = onToggle,
        selected = order > 0,
        modifier = modifier,
        trailing = {
            IconButton(onClick = onOpen, modifier = Modifier.testTag(PickerTags.details(exercise.id))) {
                Icon(
                    painterResource(LioraIcons.Exercises),
                    contentDescription = stringResource(Res.string.cd_exercise_details, exercise.name),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (order > 0) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = order.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        },
    )
}

/** Test tags for the exercise picker. */
object PickerTags {
    /** The button that opens an exercise's page from its row. */
    fun details(exerciseId: String) = "picker.details.$exerciseId"
}
