package app.liora.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import app.liora.core.data.AppStartup
import app.liora.core.data.backup.CopyCounts
import app.liora.core.data.backup.DatedCopy
import app.liora.core.data.body.BodyRepository
import app.liora.core.data.routine.RoutineRepository
import app.liora.core.data.settings.SettingsRepository
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.sync.SyncUnreachableException
import app.liora.core.data.workout.ActiveWorkoutRepository
import app.liora.core.data.workout.WorkoutHistoryRepository
import app.liora.core.database.dao.LocalMetaDao
import app.liora.core.database.model.LocalMetaEntity
import app.liora.core.model.Mass
import app.liora.core.model.MeasurementType
import app.liora.core.model.RepRange
import app.liora.core.model.Routine
import app.liora.core.model.RoutineExercise
import app.liora.core.model.RoutineSet
import app.liora.core.model.SyncStore
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.time.Clock
import kotlin.time.Instant

/** The dated copies in Google Drive: the list, what going back to one would do, doing it, and undoing it. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = TestLioraApplication::class)
class CopiesFlowTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val koin get() = GlobalContext.get()
    private val sync get() = koin.get<SyncRepository>()
    private val drive get() = koin.get<TestSyncStore>()
    private val copies get() = drive.copies as TestCopies
    private val routines get() = koin.get<RoutineRepository>()
    private val history get() = koin.get<WorkoutHistoryRepository>()
    private val originalZone = java.util.TimeZone.getDefault()
    private val zone = TimeZone.of(ZONE)

    @Before
    fun seed() {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(ZONE))
        // Tuesday, 22 December 2026: what the screen calls today.
        val now = at(LocalDate(2026, 12, 22), 19, 30)
        loadKoinModules(module { single<Clock> { FixedClock(now) } })
        runBlocking {
            koin.get<AppStartup>().run()
            listOf("push" to "Push Day", "pull" to "Pull Day").forEach { (id, name) ->
                routines.save(routine(id, name))
            }
            repeat(2) {
                koin.get<ActiveWorkoutRepository>().startFromRoutine("push")
                koin.get<ActiveWorkoutRepository>().finish()
            }
            weighIn(82.5)
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        java.util.TimeZone.setDefault(originalZone)
    }

    @Test
    @Config(qualifiers = COVER)
    fun goingBackAndUndoingIt() {
        syncedForMonths()
        // Then things go wrong: a routine deleted, a workout too, a weigh-in mistyped, and one more routine.
        runBlocking { mishaps() }
        openCopies()
        waitForText("Today")
        composeRule.onNodeWithText("Yesterday").assertIsDisplayed()
        composeRule.onNodeWithText("December 2026").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/copies_dark.png")

        composeRule.onNodeWithText("Yesterday").performClick()
        waitForText("Go back to Dec 21, 2026?")
        composeRule.onNodeWithText("What changes").assertIsDisplayed()
        assertEquals(2, count("1 returns"))
        assertEquals(1, count("1 changes back"))
        captureScreenRoboImage("src/test/screenshots/copies_go_back_dark.png")

        // Not now: nothing happens.
        composeRule.onNodeWithText("Cancel").performClick()
        waitUntilGone("What changes")
        assertNull(runBlocking { routines.get("push") })

        composeRule.onNodeWithText("Yesterday").performClick()
        waitForText("What changes")
        composeRule.onNodeWithText("Go back").performClick()
        waitForText("You went back to Dec 21, 2026")
        waitUntilGone("What changes")
        runBlocking {
            assertNotNull(routines.get("push"))
            // What was made since stays.
            assertNotNull(routines.get("legs"))
            assertEquals(2, history.trainingStarts.first().size)
            // Going back happened just now; the screenshot shows the same time on every day.
            val times = listOf(at(LocalDate(2026, 12, 22), 19, 30), at(LocalDate(2026, 12, 21), 7, 12))
            val wentBack = times.joinToString(" ") { it.toEpochMilliseconds().toString() }
            koin.get<LocalMetaDao>().put(LocalMetaEntity("went_back", wentBack))
        }
        waitForText("Tue, Dec 22 at 7:30", substring = true)
        composeRule.onRoot().captureRoboImage("src/test/screenshots/copies_went_back_dark.png")

        composeRule.onNodeWithText("Undo").performClick()
        waitForText("Undo going back?")
        assertEquals(2, count("1 is deleted"))
        assertEquals(2, count("Undo"))
        captureScreenRoboImage("build/outputs/roborazzi/copies_undo_dark.png")
        composeRule.onAllNodesWithText("Undo")[1].performClick()
        waitUntilGone("You went back to Dec 21, 2026")
        waitUntilGone("Undo going back?")
        assertNull(runBlocking { routines.get("push") })
        assertEquals(1, runBlocking { history.trainingStarts.first().size })
    }

    @Test
    @Config(qualifiers = COVER)
    fun nothingChangedSince() {
        syncedForMonths()
        openCopies()
        waitForText("Today")
        composeRule.onNodeWithText("Today").performClick()
        waitForText("Nothing in it has changed")
        composeRule.onNodeWithText("Go back").assertDoesNotExist()
        captureScreenRoboImage("src/test/screenshots/copies_same_dark.png")
        composeRule.onNodeWithText("Close").performClick()
        waitUntilGone("Nothing in it has changed")
    }

    @Test
    @Config(qualifiers = COVER)
    fun noCopiesYetAndNoWayToThem() {
        runBlocking { sync.connect(SyncStore.GoogleDrive, TEST_ACCOUNT) }
        copies.failure = SyncUnreachableException("offline")
        openCopies()
        waitForText("The copies are out of reach")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/copies_unreachable_dark.png")

        copies.failure = null
        composeRule.onNodeWithText("Try again").performClick()
        waitForText("No time travel yet")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/copies_none_dark.png")
    }

    @Test
    @Config(qualifiers = COVER)
    fun aCopyThatsGoneLeavesTheList() {
        syncedForMonths()
        openCopies()
        waitForText("Yesterday")
        copies.all.removeAll { (copy, _) -> copy.id == "2026-12-21" }
        composeRule.onNodeWithText("Yesterday").performClick()
        waitForText("That copy isn’t there any more.")
        waitUntilGone("Yesterday")
        composeRule.onNodeWithText("Today").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER_LIGHT)
    fun inLightAndWithoutGlass() {
        syncedForMonths()
        openCopies()
        waitForText("Today")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/copies_light.png")
        runBlocking {
            val times = listOf(at(LocalDate(2026, 12, 22), 19, 30), at(LocalDate(2026, 12, 21), 7, 12))
            val wentBack = times.joinToString(" ") { it.toEpochMilliseconds().toString() }
            koin.get<LocalMetaDao>().put(LocalMetaEntity("went_back", wentBack))
            koin.get<SettingsRepository>().update { it.copy(glass = false) }
        }
        waitForText("You went back to Dec 21, 2026")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/copies_solid_light.png")
    }

    @Test
    @Config(qualifiers = INNER)
    fun onTheInnerScreen() {
        syncedForMonths()
        runBlocking { mishaps() }
        openCopies()
        waitForText("Yesterday")
        composeRule.onNodeWithText("Yesterday").performClick()
        waitForText("What changes")
        captureScreenRoboImage("src/test/screenshots/copies_inner_dark.png")
    }

    @Test
    @Config(qualifiers = "de-$COVER")
    fun german() {
        syncedForMonths()
        runBlocking { mishaps() }
        openCopies("Einstellungen", "Deine Daten", "Synchronisierung", "Frühere Stände")
        waitForText("Heute")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/de_copies_dark.png")
        composeRule.onNodeWithText("Gestern").performClick()
        waitForText("Zurück zum Stand vom 21. Dez. 2026?")
        captureScreenRoboImage("src/test/screenshots/de_copies_go_back_dark.png")
    }

    /** Connects and syncs once, then has the copy that made stand for those of the last months, too. */
    private fun syncedForMonths() {
        runBlocking {
            sync.connect(SyncStore.GoogleDrive, TEST_ACCOUNT)
            sync.sync(SyncStore.GoogleDrive)
        }
        val (copy, content) = copies.all.single()
        assertEquals(CopyCounts(workouts = 2, routines = 2, measurements = 1), copy.counts)
        copies.all.clear()
        COPIES.forEach { (day, workouts) ->
            val madeAt = at(day, hour = 7, minute = 12)
            val dated = content.decodeToString().replace(EXPORTED_AT, "\"exportedAt\":\"$madeAt\"")
            copies.all +=
                DatedCopy(day.toString(), madeAt, day.toString(), copy.counts.copy(workouts = workouts)) to
                dated.encodeToByteArray()
        }
    }

    private suspend fun mishaps() {
        routines.delete("push")
        routines.save(routine("legs", "Leg Day"))
        history.delete(
            history.workouts
                .first()
                .first()
                .id,
        )
        weighIn(28.5)
    }

    private suspend fun weighIn(kilograms: Double) =
        koin.get<BodyRepository>().saveDay(
            LocalDate(2026, 12, 20),
            mapOf(MeasurementType.Bodyweight to kilograms),
            zone,
        )

    private fun routine(
        id: String,
        name: String,
    ) = Routine(
        id = id,
        name = name,
        exercises =
            listOf(
                RoutineExercise(
                    id = "$id-e",
                    exerciseId = "fedb.Barbell_Bench_Press_-_Medium_Grip",
                    sets = List(3) { RoutineSet("$id-$it", weight = Mass(60.0), reps = RepRange(8, 12)) },
                ),
            ),
    )

    /** Settings › Your data › Sync › Google Drive › Earlier copies. */
    private fun openCopies(
        settings: String = "Settings",
        section: String = "Your data",
        row: String = "Sync",
        copies: String = "Earlier copies",
    ) {
        Robolectric.buildActivity(MainActivity::class.java).setup()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(settings).performClick()
        composeRule.waitUntil(TIMEOUT_MS) {
            composeRule.onAllNodes(hasScrollToKeyAction()).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("data")
        waitForText(section)
        composeRule.onNodeWithText(row).performClick()
        waitForText("Google Drive")
        composeRule.onNodeWithText("Google Drive").performClick()
        waitForText(copies)
        composeRule.onNodeWithText(copies).performScrollTo().performClick()
    }

    private fun count(text: String) = composeRule.onAllNodesWithText(text).fetchSemanticsNodes().size

    // Room emits on a background dispatcher that Compose's idling doesn't track, so wait explicitly.
    private fun waitForText(
        text: String,
        substring: Boolean = false,
    ) = composeRule.waitUntil(TIMEOUT_MS) {
        composeRule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitUntilGone(text: String) = composeRule.waitUntil(TIMEOUT_MS) { count(text) == 0 }

    private fun at(
        day: LocalDate,
        hour: Int,
        minute: Int,
    ): Instant = LocalDateTime(day.year, day.month, day.day, hour, minute).toInstant(zone)

    private class FixedClock(
        private val now: Instant,
    ) : Clock {
        override fun now() = now
    }

    private companion object {
        const val COVER = "w411dp-h960dp-night-xxhdpi"
        const val COVER_LIGHT = "w411dp-h960dp-notnight-xxhdpi"
        const val INNER = "w984dp-h1092dp-night-xhdpi"
        const val ZONE = "Europe/Vienna"
        const val TIMEOUT_MS = 10_000L
        val EXPORTED_AT = Regex("\"exportedAt\":\"[^\"]*\"")

        /** The days with a copy, newest first, and the workouts there were by then. */
        val COPIES =
            listOf(
                LocalDate(2026, 12, 22) to 214,
                LocalDate(2026, 12, 21) to 213,
                LocalDate(2026, 12, 19) to 213,
                LocalDate(2026, 12, 17) to 212,
                LocalDate(2026, 12, 13) to 209,
                LocalDate(2026, 11, 30) to 201,
                LocalDate(2026, 10, 31) to 186,
                LocalDate(2026, 9, 30) to 172,
            )
    }
}
