package app.liora.android

import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import app.liora.android.ui.ShellTags
import app.liora.core.data.AppStartup
import app.liora.core.data.routine.RoutineRepository
import app.liora.core.data.settings.SettingsRepository
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.sync.SyncSignInNeededException
import app.liora.core.data.sync.SyncUnreachableException
import app.liora.core.data.workout.WorkoutHistoryRepository
import app.liora.core.model.FinishedWorkout
import app.liora.core.model.LoggedSet
import app.liora.core.model.Mass
import app.liora.core.model.RepRange
import app.liora.core.model.Routine
import app.liora.core.model.RoutineExercise
import app.liora.core.model.RoutineSet
import app.liora.core.model.SyncStore
import app.liora.core.model.WorkoutExercise
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.minutes

/** Pulling the Train tab down syncs: the drop that comes out from under the bar, its tick, and what it says. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = TestLioraApplication::class)
class PullToSyncTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val koin get() = GlobalContext.get()
    private val sync get() = koin.get<SyncRepository>()
    private val scheduler get() = koin.get<TestSyncScheduler>()
    private val list get() = composeRule.onNode(hasScrollToIndexAction())
    private val originalZone = java.util.TimeZone.getDefault()
    private val background = CoroutineScope(Dispatchers.Default)
    private val asked = CopyOnWriteArrayList<SyncStore>()

    /** Completed, the syncs that were asked for go ahead. */
    private val network = CompletableDeferred<Unit>()

    @Before
    fun seed() {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(ZONE))
        loadKoinModules(WeekAsOf.module(LocalDate(2026, 12, 23)))
        runBlocking {
            koin.get<AppStartup>().run()
            ROUTINES.forEach { koin.get<RoutineRepository>().save(it) }
            WORKOUTS.forEach { koin.get<WorkoutHistoryRepository>().save(it) }
        }
    }

    @After
    fun tearDown() {
        background.cancel()
        stopKoin()
        java.util.TimeZone.setDefault(originalZone)
    }

    @Test
    @Config(qualifiers = COVER)
    fun pullingDownSyncsAndTicks() {
        connect(SyncStore.GoogleDrive)
        launch()
        pull(HALFWAY)
        capture("pull_halfway_dark")
        // Not far enough: letting go asks for nothing.
        list.performTouchInput { up() }
        composeRule.waitForIdle()
        assertTrue(asked.isEmpty())

        pull(FAR_ENOUGH)
        capture("pull_far_enough_dark")
        list.performTouchInput { up() }
        waitFor("Syncing")
        assertEquals(listOf(SyncStore.GoogleDrive), asked)
        capture("pull_syncing_dark")
        // Pulling again meanwhile doesn't ask again.
        pull(FAR_ENOUGH)
        list.performTouchInput { up() }

        network.complete(Unit)
        waitFor("Everything is in step")
        capture("pull_done_dark")
        waitUntilGone("Everything is in step")
        assertEquals(1, asked.size)
    }

    @Test
    @Config(qualifiers = COVER)
    fun withoutSyncThereIsNothingToPullFor() {
        launch()
        pull(FAR_ENOUGH)
        capture("pull_nothing_dark")
        list.performTouchInput { up() }
        pass(1)
        composeRule.onNode(hasContentDescription("Syncing")).assertDoesNotExist()
        assertTrue(asked.isEmpty())
    }

    @Test
    @Config(qualifiers = COVER)
    fun aServerOutOfReachIsSaidAndTheRestTicks() {
        connect(SyncStore.HomeServer, SyncStore.GoogleDrive)
        koin.get<TestServer>().failure = SyncUnreachableException("away from home")
        network.complete(Unit)
        launch()
        pull(FAR_ENOUGH)
        list.performTouchInput { up() }
        waitFor("Everything is in step")
        val news = "Google Drive is up to date. Your server can’t be reached right now."
        waitForText(news)
        capture("pull_server_away_dark")
        val tabs = composeRule.onNodeWithTag(ShellTags.NAVIGATION_BAR).getUnclippedBoundsInRoot()
        val said = composeRule.onNodeWithText(news).getUnclippedBoundsInRoot()
        val gap = tabs.top - said.bottom
        assertTrue("it's $gap above the tabs", gap in 0.dp..CLOSE_BY)
    }

    @Test
    @Config(qualifiers = COVER)
    fun offlineItWaitsForANetwork() {
        connect(SyncStore.GoogleDrive)
        launch()
        pull(FAR_ENOUGH)
        list.performTouchInput { up() }
        waitFor("Syncing")
        waitForText("No connection right now. Liora syncs as soon as there is one.")
        waitUntilGone("Syncing")
    }

    @Test
    @Config(qualifiers = COVER)
    fun whatOnlyTheUserCanSolveLeadsToSettings() {
        connect(SyncStore.GoogleDrive)
        koin.get<TestSyncStore>().failure = SyncSignInNeededException()
        network.complete(Unit)
        launch()
        pull(FAR_ENOUGH)
        list.performTouchInput { up() }
        waitForText("Google Drive needs you for a moment.")
        composeRule.onNodeWithText("Show").performClick()
        waitForText("Your server")
        composeRule.onNodeWithText("Google Drive").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = LIGHT_COVER)
    fun inLightGlass() {
        connect(SyncStore.GoogleDrive)
        launch()
        pull(FAR_ENOUGH)
        capture("pull_far_enough_light")
    }

    @Test
    @Config(qualifiers = LIGHT_COVER)
    fun inTheSolidLook() {
        runBlocking { koin.get<SettingsRepository>().update { it.copy(glass = false) } }
        connect(SyncStore.GoogleDrive)
        launch()
        pull(FAR_ENOUGH)
        capture("pull_solid_light")
    }

    @Test
    @Config(qualifiers = "de-$INNER")
    fun besideARoutineOnTheInnerScreen() {
        connect(SyncStore.HomeServer, SyncStore.GoogleDrive)
        koin.get<TestSyncStore>().failure = SyncUnreachableException("offline")
        koin.get<TestServer>().failure = SyncUnreachableException("away from home")
        network.complete(Unit)
        launch()
        pull(FAR_ENOUGH)
        capture("fold_inner_de_pull_dark")
        list.performTouchInput { up() }
        waitForText("Weder dein Server noch Google Drive ist gerade erreichbar.")
        capture("fold_inner_de_pull_neither_dark")
    }

    private fun connect(vararg stores: SyncStore) {
        runBlocking { stores.forEach { sync.connect(it, TEST_ACCOUNT) } }
        // From here on, as the background work does it: once there's a network.
        scheduler.onAsked = { store ->
            asked += store
            background.launch {
                network.await()
                sync.sync(store)
            }
        }
    }

    private fun launch() {
        Robolectric.buildActivity(MainActivity::class.java).setup()
        waitForText("Legs")
        // Coming to the front asks for a sync too; only the pulls count here.
        composeRule.waitForIdle()
        asked.clear()
    }

    /** Pulls the list down by [distance] and holds it there. */
    private fun pull(distance: Int) {
        list.performTouchInput {
            down(Offset(centerX, height * FROM))
            repeat(STEPS) { moveBy(Offset(0f, distance.dp.toPx() / STEPS)) }
        }
        composeRule.waitForIdle()
    }

    private fun capture(name: String) = composeRule.onRoot().captureRoboImage("src/test/screenshots/$name.png")

    /** Lets time go by on the main thread, where the screen waits. */
    private fun pass(seconds: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(seconds, TimeUnit.SECONDS)
        composeRule.waitForIdle()
    }

    private fun waitFor(description: String) =
        composeRule.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idleFor(TICK_MS, TimeUnit.MILLISECONDS)
            composeRule.onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isNotEmpty()
        }

    private fun waitUntilGone(description: String) =
        composeRule.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idleFor(TICK_MS, TimeUnit.MILLISECONDS)
            composeRule.onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isEmpty()
        }

    private fun waitForText(text: String) =
        composeRule.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idleFor(TICK_MS, TimeUnit.MILLISECONDS)
            composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }

    private companion object {
        const val COVER = "w411dp-h960dp-night-xxhdpi"
        const val LIGHT_COVER = "w411dp-h960dp-notnight-xxhdpi"
        const val INNER = "w984dp-h1092dp-night-xhdpi"
        const val ZONE = "Europe/Vienna"
        const val TIMEOUT_MS = 10_000L
        const val TICK_MS = 50L

        // How far the finger goes, in dp, and from where on the list.
        const val HALFWAY = 90
        const val FAR_ENOUGH = 240
        const val STEPS = 12
        val CLOSE_BY = 48.dp
        const val FROM = 0.4f

        const val BENCH = "fedb.Barbell_Bench_Press_-_Medium_Grip"
        const val SQUAT = "fedb.Barbell_Squat"

        fun routine(
            name: String,
            vararg exercises: String,
        ) = Routine(
            id = name,
            name = name,
            exercises =
                exercises.map { exercise ->
                    RoutineExercise(
                        id = "$name-$exercise",
                        exerciseId = exercise,
                        sets = List(3) { RoutineSet("$name-$exercise-$it", weight = Mass(60.0), reps = RepRange(10)) },
                    )
                },
        )

        val ROUTINES =
            listOf(
                routine("Push", BENCH, "fedb.Standing_Military_Press"),
                routine("Pull", "fedb.Pullups", "fedb.Bent_Over_Barbell_Row"),
                routine("Legs", SQUAT, "fedb.Leg_Press"),
            )

        val WORKOUTS =
            listOf(14 to BENCH, 16 to SQUAT, 21 to BENCH).map { (day, exercise) ->
                val start = LocalDateTime(2026, 12, day, 17, 30).toInstant(TimeZone.of(ZONE))
                val set = LoggedSet(id = "set-$day", weight = Mass(80.0), reps = 8, completedAt = start)
                FinishedWorkout(
                    id = "workout-$day",
                    name = "Workout",
                    startedAt = start,
                    endedAt = start + 50.minutes,
                    exercises =
                        listOf(
                            WorkoutExercise(
                                id = "exercise-$day",
                                exerciseId = exercise,
                                sets = listOf(set),
                            ),
                        ),
                )
            }
    }
}
