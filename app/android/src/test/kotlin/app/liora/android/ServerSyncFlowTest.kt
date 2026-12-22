package app.liora.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import app.liora.core.data.AppStartup
import app.liora.core.data.body.BodyRepository
import app.liora.core.data.settings.SettingsRepository
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.sync.SyncSignInNeededException
import app.liora.core.data.sync.SyncUnreachableException
import app.liora.core.database.dao.LocalMetaDao
import app.liora.core.database.model.LocalMetaEntity
import app.liora.core.model.MeasurementType
import app.liora.core.model.SyncStore
import app.liora.core.ui.ScannedCode
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.time.Clock
import kotlin.time.Instant

/** The user's own server in Settings: connecting by its code, how it goes, and what happens when it doesn't. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = TestLioraApplication::class)
class ServerSyncFlowTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val koin get() = GlobalContext.get()
    private val sync get() = koin.get<SyncRepository>()
    private val server get() = koin.get<TestServer>()
    private val screens get() = koin.get<TestServerScreens>()

    private lateinit var activity: ActivityController<MainActivity>
    private val originalZone = java.util.TimeZone.getDefault()
    private val now = LocalDateTime(2026, 12, 22, 19, 30).toInstant(TimeZone.of(ZONE))

    @Before
    fun seed() {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(ZONE))
        loadKoinModules(module { single<Clock> { FixedClock(now) } })
        runBlocking { koin.get<AppStartup>().run() }
    }

    @After
    fun tearDown() {
        stopKoin()
        java.util.TimeZone.setDefault(originalZone)
    }

    @Test
    @Config(qualifiers = COVER)
    fun scanningTheCodeConnectsAndSyncs() {
        weighIn()
        openServer()
        waitForText("Bring your training home")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/server_off_dark.png")

        composeRule.onNodeWithText("Scan the code").performClick()
        waitForText("Everything is on your server", or = "1 change waiting")
        composeRule.onNodeWithText(TestServer.ADDRESS).assertIsDisplayed()
        // Android asked once, now that Liora wanted into the home network.
        assertEquals(1, screens.asked)

        synced(SyncStore.HomeServer)
        waitForText("Everything is on your server")
        waitForText("Synced today at 7:30", substring = true)
        composeRule.onRoot().captureRoboImage("src/test/screenshots/server_on_dark.png")

        composeRule.onNodeWithText("Disconnect").performScrollTo().performClick()
        waitForText("Your data stays on this phone and on your server", substring = true)
        composeRule.onNodeWithText("Stop syncing").performClick()
        waitForText("Bring your training home")
        assertNull(runBlocking { sync.state(SyncStore.HomeServer).first().account })
    }

    @Test
    @Config(qualifiers = COVER)
    fun typingTheCodeInSaysWhatsWrong() {
        openServer()
        waitForText("Or type it in")
        composeRule.onNodeWithText("Connect").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText("Address").performTextInput("192.168.1.10")
        composeRule.onNodeWithText("Code").performTextInput("WRNG-CODE")
        composeRule.onNodeWithText("Connect").performClick()
        waitForText("That code doesn’t work. The server’s page always shows the current one.")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/server_wrong_code_dark.png")
    }

    @Test
    @Config(qualifiers = COVER)
    fun someOtherCodeIsntAServer() {
        screens.scanned = ScannedCode.Found("https://example.com/menu")
        openServer()
        waitForText("Scan the code")
        composeRule.onNodeWithText("Scan the code").performClick()
        waitForText("That’s not a Liora server’s code.")

        screens.scanned = ScannedCode.Unavailable
        composeRule.onNodeWithText("Scan the code").performClick()
        waitForText("The scanner isn’t ready", substring = true)

        // Closing the scanner says nothing.
        screens.scanned = ScannedCode.Cancelled
        composeRule.onNodeWithText("Scan the code").performClick()
        composeRule.waitForIdle()
        assertEquals(0, screens.asked)
    }

    @Test
    @Config(qualifiers = COVER)
    fun sayingNoToAndroidCanBeTakenBack() {
        screens.answer = false
        openServer()
        waitForText("Scan the code")
        composeRule.onNodeWithText("Scan the code").performClick()
        waitForText("Android doesn’t let Liora into your network yet.", substring = true)
        composeRule.onRoot().captureRoboImage("src/test/screenshots/server_not_allowed_dark.png")

        screens.answer = true
        composeRule.onNodeWithText("Allow").performClick()
        // The code scanned is still good, so it goes straight on.
        waitForText(TestServer.ADDRESS)
        waitForText("Last synced")
    }

    @Test
    @Config(qualifiers = COVER)
    fun allowingItInAndroidsSettingsCountsOnComingBack() {
        screens.answer = false
        openServer()
        waitForText("Scan the code")
        composeRule.onNodeWithText("Scan the code").performClick()
        waitForText("Android doesn’t let Liora into your network yet.", substring = true)

        activity.pause()
        screens.allowed = true
        activity.resume()
        composeRule.waitUntil(TIMEOUT_MS) {
            composeRule
                .onAllNodesWithText("Android doesn’t let Liora", substring = true)
                .fetchSemanticsNodes()
                .isEmpty()
        }
        composeRule.onNodeWithText("Scan the code").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun aServerThatForgotThisPhoneIsConnectedAgain() {
        connected()
        server.failure = SyncSignInNeededException()
        runBlocking { sync.sync(SyncStore.HomeServer) }
        openServer()
        waitForText("Your server doesn’t know this phone any more. Connect it again.")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/server_forgotten_dark.png")

        server.failure = null
        composeRule.onNodeWithText("Connect again").performClick()
        // It's likely where it was, so the address is filled in.
        waitForText(TestServer.ADDRESS)
        composeRule.onNodeWithText("Scan the code").performScrollTo().performClick()
        waitForText("Last synced")
        assertNull(runBlocking { sync.state(SyncStore.HomeServer).first().problem })
    }

    @Test
    @Config(qualifiers = COVER)
    fun theOverviewShowsBothPlaces() {
        openSync()
        waitForText("Never skip backup day")
        composeRule.onNodeWithText("On a computer at home").assertIsDisplayed()
        composeRule.onNodeWithText("In a folder only Liora sees").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/sync_none_dark.png")

        connected()
        runBlocking { sync.connect(SyncStore.GoogleDrive, TEST_ACCOUNT) }
        SyncStore.entries.forEach(::synced)
        composeRule.waitUntil(TIMEOUT_MS) {
            composeRule.onAllNodesWithText("Synced today at 7:30", substring = true).fetchSemanticsNodes().size == 2
        }
        composeRule.onRoot().captureRoboImage("src/test/screenshots/sync_both_dark.png")

        // Away from home the server can't be reached, which is no cause for alarm.
        server.failure = SyncUnreachableException("away")
        runBlocking { sync.sync(SyncStore.HomeServer) }
        waitForText("Can’t be reached right now")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/sync_away_dark.png")
    }

    @Test
    @Config(qualifiers = LIGHT)
    fun theServerInLight() {
        openServer()
        waitForText("Bring your training home")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/server_off_light.png")
    }

    @Test
    @Config(qualifiers = LIGHT)
    fun theServerWithGlassOff() {
        runBlocking { koin.get<SettingsRepository>().update { it.copy(glass = false) } }
        connected()
        openServer()
        waitForText("Last synced")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/server_on_solid_light.png")
    }

    @Test
    @Config(qualifiers = INNER)
    fun theServerOnTheInnerScreen() {
        openServer()
        waitForText("Bring your training home")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/server_off_inner_dark.png")
    }

    @Test
    @Config(qualifiers = "de-$COVER")
    fun theServerInGerman() {
        openSync(settings = "Einstellungen", section = "Deine Daten", row = "Synchronisierung")
        waitForText("Dein Server")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/de_sync_none_dark.png")
        composeRule.onNodeWithText("Dein Server").performScrollTo().performClick()
        waitForText("Hol dein Training nach Hause")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/de_server_off_dark.png")
    }

    private fun weighIn() =
        runBlocking {
            koin.get<BodyRepository>().saveDay(
                LocalDate(2026, 10, 1),
                mapOf(MeasurementType.Bodyweight to 82.5),
                TimeZone.currentSystemDefault(),
            )
        }

    /**
     * A sync that went through at [now]: the app may have made the sync engine before the test fixed the clock, and
     * the pictures shouldn't change with the time of day.
     */
    private fun synced(store: SyncStore) =
        runBlocking {
            sync.sync(store)
            val key = if (store == SyncStore.HomeServer) "sync_server_last" else "sync_last"
            koin.get<LocalMetaDao>().put(LocalMetaEntity(key, now.toEpochMilliseconds().toString()))
        }

    private fun connected() {
        screens.allowed = true
        runBlocking { sync.connect(SyncStore.HomeServer, "server-1", shownAs = TestServer.ADDRESS) }
    }

    /** Settings › Your data › Sync › Your server. */
    private fun openServer() {
        openSync()
        waitForText("Your server")
        composeRule.onNodeWithText("Your server").performScrollTo().performClick()
    }

    /** Settings › Your data › Sync. */
    private fun openSync(
        settings: String = "Settings",
        section: String = "Your data",
        row: String = "Sync",
    ) {
        activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(settings).performClick()
        composeRule.waitUntil(TIMEOUT_MS) {
            composeRule.onAllNodes(hasScrollToKeyAction()).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("data")
        waitForText(section)
        composeRule.onNodeWithText(row).performClick()
    }

    // Room emits on a background dispatcher that Compose's idling doesn't track, so wait explicitly.
    private fun waitForText(
        text: String,
        substring: Boolean = false,
        or: String? = null,
    ) = composeRule.waitUntil(TIMEOUT_MS) {
        listOfNotNull(text, or).any {
            composeRule.onAllNodesWithText(it, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private class FixedClock(
        private val now: Instant,
    ) : Clock {
        override fun now() = now
    }

    private companion object {
        const val ZONE = "Europe/Vienna"
        const val COVER = "w411dp-h960dp-night-xxhdpi"
        const val LIGHT = "w411dp-h960dp-notnight-xxhdpi"
        const val INNER = "w984dp-h1092dp-night-xhdpi"
        const val TIMEOUT_MS = 10_000L
    }
}
