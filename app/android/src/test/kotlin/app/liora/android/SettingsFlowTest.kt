package app.liora.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import app.liora.core.data.AppStartup
import app.liora.core.data.settings.SettingsRepository
import app.liora.core.domain.OneRepMaxFormula
import app.liora.core.domain.RestSound
import app.liora.core.domain.ThemeMode
import app.liora.core.model.DistanceUnit
import app.liora.core.model.LengthUnit
import app.liora.core.model.Units
import app.liora.core.model.WeightUnit
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds

/** Settings: every choice shows what it's set to, and a change is saved and used right away. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = TestLioraApplication::class)
class SettingsFlowTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val settings get() = GlobalContext.get().get<SettingsRepository>()
    private val sounds get() = GlobalContext.get().get<RecordingRestSoundPlayer>()

    @Before
    fun seed() = runBlocking { GlobalContext.get().get<AppStartup>().run() }

    @After
    fun tearDown() = stopKoin()

    @Test
    @Config(qualifiers = COVER)
    fun choicesAreSavedAndShown() {
        openSettings()
        composeRule.onNodeWithText("Rest between sets").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/settings_dark.png")

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Estimated 1RM"))
        composeRule.onNodeWithText("Estimated 1RM").performClick()
        composeRule.onNodeWithText("Brzycki").performClick()
        waitForText("Brzycki")

        // Below the Workout section's switches on the cover screen.
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Stall alert after"))
        composeRule.onNodeWithText("Stall alert after").performClick()
        composeRule.onNodeWithText("4 weeks without a new best").performClick()
        waitForText("4 weeks without a new best")

        // Back up to the Workout section, clear of the top bar.
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("workout")
        composeRule.onNodeWithText("Rest between sets").performClick()
        composeRule.onNodeWithText("2:30").performClick()
        waitForText("2:30")

        // Each sound plays as it's picked, and the dialog stays open to try the next.
        composeRule.onNodeWithText("Sound when rest is up").performClick()
        composeRule.onNodeWithText("Bell").performClick()
        composeRule.onNodeWithText("Marimba").performClick()
        composeRule.onNodeWithText("Done").performClick()
        waitForText("Marimba")
        composeRule.waitUntil(TIMEOUT_MS) { sounds.played.size == 2 }
        assertEquals(listOf(RestSound.Bell, RestSound.Marimba), sounds.played)

        // The light theme applies at once, everywhere.
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Theme"))
        composeRule.onNodeWithText("Theme").performClick()
        composeRule.onNodeWithText("Light").performClick()
        waitForText("Light")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/settings_light.png")

        val saved = runBlocking { settings.current() }
        assertEquals(OneRepMaxFormula.Brzycki, saved.oneRepMaxFormula)
        assertEquals(28.days, saved.stallWindow)
        assertEquals(150.seconds, saved.rest.working)
        assertEquals(RestSound.Marimba, saved.restSound)
        assertEquals(ThemeMode.Light, saved.theme)
    }

    @Test
    @Config(qualifiers = COVER)
    fun unitsAndTheRpeColumn() {
        openSettings()
        composeRule.onNodeWithText("Kilograms (kg)").assertIsDisplayed()

        // The units at the top, clear of the tabs floating over the list's end.
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("units")
        composeRule.onNodeWithText("Weight").performClick()
        composeRule.onNodeWithText("Pounds (lb)").performClick()
        // The dialog closes at once; the row shows the choice once it's saved.
        waitForText("Pounds (lb)")
        composeRule.onNodeWithText("Distance").performClick()
        composeRule.onNodeWithText("Miles and yards").performClick()
        waitForText("Miles and yards")
        composeRule.onNodeWithText("Body measurements").performClick()
        composeRule.onNodeWithText("Inches (in)").performClick()
        waitForText("Inches (in)")
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("workout")
        composeRule.onNodeWithText("RPE column").performClick()
        waitForSwitch("RPE column", on = true)
        // Racing last time, and the screen staying on through a workout, are on until turned off.
        composeRule.onNodeWithText("Race last time").performClick()
        waitForSwitch("Race last time", on = false)
        composeRule.onNodeWithText("Keep the screen on").performClick()
        waitForSwitch("Keep the screen on", on = false)
        composeRule.onRoot().captureRoboImage("src/test/screenshots/settings_units_dark.png")

        val saved = runBlocking { settings.current() }
        assertEquals(Units(WeightUnit.Pound, DistanceUnit.Mile, LengthUnit.Inch), saved.units)
        assertTrue(saved.rpe)
        assertFalse(saved.raceLastTime)
        assertFalse(saved.keepScreenOn)
    }

    @Test
    @Config(qualifiers = INNER)
    fun innerScreen() {
        openSettings()
        composeRule.onNodeWithText("Epley").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/fold_inner_settings_dark.png")
    }

    @Test
    @Config(qualifiers = "de-$COVER")
    fun german() {
        openSettings("Einstellungen")
        waitForText("Pause zwischen Sätzen")
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("3 Wochen ohne neue Bestleistung"))
        composeRule.onNodeWithText("3 Wochen ohne neue Bestleistung").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/de_settings_dark.png")
    }

    private fun openSettings(label: String = "Settings") {
        Robolectric.buildActivity(MainActivity::class.java).setup()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(label).performClick()
        // The Workout section's switches, at the top in any language.
        composeRule.waitUntil(TIMEOUT_MS) { composeRule.onAllNodes(isToggleable()).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Waits until the switch in the row titled [title] is [on], as the setting is saved. */
    private fun waitForSwitch(
        title: String,
        on: Boolean,
    ) = composeRule.waitUntil(TIMEOUT_MS) {
        val state = if (on) isOn() else isOff()
        composeRule
            .onAllNodes(
                isToggleable() and state and hasAnyAncestor(hasText(title)),
            ).fetchSemanticsNodes()
            .isNotEmpty()
    }

    // Room emits on a background dispatcher that Compose's idling doesn't track, so wait explicitly.
    private fun waitForText(text: String) =
        composeRule.waitUntil(TIMEOUT_MS) {
            composeRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }

    private companion object {
        const val COVER = "w411dp-h960dp-night-xxhdpi"
        const val INNER = "w984dp-h1092dp-night-xhdpi"
        const val TIMEOUT_MS = 20_000L
    }
}
