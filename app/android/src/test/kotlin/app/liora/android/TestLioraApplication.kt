package app.liora.android

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.AndroidSQLiteDriver
import app.liora.android.health.HealthConnectScreensFactory
import app.liora.android.sync.CloudConsentFactory
import app.liora.android.sync.HomeServerScreensFactory
import app.liora.core.data.backup.CopyCounts
import app.liora.core.data.backup.CopyStore
import app.liora.core.data.backup.DatedCopy
import app.liora.core.data.body.BodyReading
import app.liora.core.data.health.HealthAccess
import app.liora.core.data.health.HealthAvailability
import app.liora.core.data.health.HealthReadings
import app.liora.core.data.health.HealthSession
import app.liora.core.data.health.HealthStore
import app.liora.core.data.sync.HomeServerPairing
import app.liora.core.data.sync.PairingCode
import app.liora.core.data.sync.PairingResult
import app.liora.core.data.sync.PairingResult.BadAddress.Reason
import app.liora.core.data.sync.PulledBatches
import app.liora.core.data.sync.SyncBackend
import app.liora.core.data.sync.SyncScheduler
import app.liora.core.data.sync.SyncStoreAccess
import app.liora.core.data.update.InstallProgress
import app.liora.core.data.update.ReleaseSource
import app.liora.core.data.update.UpdateInstaller
import app.liora.core.data.walkthrough.WalkthroughRepository
import app.liora.core.data.workout.RestSoundPlayer
import app.liora.core.database.LioraDatabase
import app.liora.core.domain.RestSound
import app.liora.core.domain.update.Release
import app.liora.core.model.SyncStore
import app.liora.core.ui.CloudConnection
import app.liora.core.ui.CloudConsent
import app.liora.core.ui.HealthConnectScreens
import app.liora.core.ui.HomeServerScreens
import app.liora.core.ui.ScannedCode
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.imageDecoderEnabled
import coil3.serviceLoaderEnabled
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.loadKoinModules
import org.koin.core.module.Module
import org.koin.dsl.bind
import org.koin.dsl.binds
import org.koin.dsl.module
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Instant

/**
 * The real app with an in-memory database on the framework SQLite driver: Robolectric provides
 * framework SQLite for the host OS, while the bundled driver only ships Android binaries. Image loading
 * has no network fetcher, so tests never hit the internet, and it decodes on the main thread, which
 * Compose's idling waits for, so local photos are in the screenshots. Rest sounds aren't played, only
 * noted ([RecordingRestSoundPlayer]).
 */
class TestLioraApplication : LioraApplication() {
    override fun onCreate() {
        super.onCreate()
        SingletonImageLoader.setUnsafe(
            ImageLoader
                .Builder(this)
                .serviceLoaderEnabled(false)
                .coroutineContext(EmptyCoroutineContext)
                // Robolectric's native ImageDecoder doesn't run on every host OS (not on Windows); BitmapFactory does.
                .imageDecoderEnabled(false)
                .build(),
        )
        loadKoinModules(module { single { RecordingRestSoundPlayer() } bind RestSoundPlayer::class })
        // Tests open on the tabs; the walkthrough's own tests ask for it (WalkthroughFlowTest).
        runBlocking { get<WalkthroughRepository>().finish() }
    }

    override fun syncModules(): List<Module> =
        listOf(
            module {
                single { TestSyncScheduler() } bind SyncScheduler::class
                single { TestSyncStore() } bind SyncStoreAccess::class
                single { TestServer() } binds arrayOf(SyncStoreAccess::class, HomeServerPairing::class)
                // The scanner and Android's permission can't be shown here either: what they answer is set by tests.
                single { TestServerScreens() }
                single { HomeServerScreensFactory { get<TestServerScreens>() } }
                // Google's consent screen can't run here: access is granted at once.
                single { CloudConsentFactory { CloudConsent { CloudConnection.Connected(TEST_ACCOUNT) } } }
            },
        )

    override fun healthModules(): List<Module> =
        listOf(
            module {
                single { TestHealthStore() } bind HealthStore::class
                // Health Connect's permission screen can't run here: everything is allowed at once.
                single {
                    HealthConnectScreensFactory {
                        val store = get<TestHealthStore>()
                        object : HealthConnectScreens {
                            override suspend fun requestPermissions(): Boolean {
                                store.access = TestHealthStore.ALLOWED
                                return true
                            }

                            override fun openSettings() = Unit

                            override fun install() = Unit
                        }
                    }
                }
            },
        )

    override fun updateModules(): List<Module> =
        listOf(
            module {
                single { TestReleases() } bind ReleaseSource::class
                single { TestUpdateInstaller() } bind UpdateInstaller::class
            },
        )

    override fun databaseModules(): List<Module> =
        listOf(
            module {
                single<RoomDatabase.Builder<LioraDatabase>> {
                    Room.inMemoryDatabaseBuilder<LioraDatabase>(androidContext())
                }
                single<SQLiteDriver> { AndroidSQLiteDriver() }
            },
        )
}

/** GitHub's latest release, as a test sets it: none by default. */
class TestReleases : ReleaseSource {
    @Volatile var latest: Release? = null

    override suspend fun latest(): Release? = latest
}

/** A release build that updates itself, at 0.4.0; downloads and installs are only noted. */
class TestUpdateInstaller : UpdateInstaller {
    override val enabled = true
    override val versionName = "0.4.0"
    override val progress = MutableStateFlow<InstallProgress>(InstallProgress.Idle)
    val started: MutableList<Release> = CopyOnWriteArrayList()

    override fun start(release: Release) {
        started += release
        progress.value = InstallProgress.Downloading(release.version, fraction = null)
    }

    override fun install() {
        (progress.value as? InstallProgress.Ready)?.let { progress.value = InstallProgress.Installing(it.version) }
    }
}

/** Notes the rest sounds asked for instead of playing them. */
class RecordingRestSoundPlayer : RestSoundPlayer {
    val played: MutableList<RestSound> = CopyOnWriteArrayList()

    override suspend fun play(sound: RestSound) {
        played += sound
    }
}

/** Syncs asked for go nowhere instead of to WorkManager: tests run them themselves. */
class TestSyncScheduler : SyncScheduler {
    /** What asking for a sync sets off; nothing, unless a test wants it to. */
    @Volatile
    var onAsked: suspend (SyncStore) -> Unit = {}

    override fun running(store: SyncStore) = MutableStateFlow(false)

    override fun start(store: SyncStore) = Unit

    override suspend fun syncNow(store: SyncStore) = onAsked(store)

    override fun stop(store: SyncStore) = Unit
}

/** The Google account tests connect sync to. */
const val TEST_ACCOUNT = "lifter@example.com"

/** What the store in memory says it takes of the Drive: 2.4 MB. */
const val USED_BYTES = 2_400_000L

/**
 * The user's own server, in memory: one at [ADDRESS] that lets phones in with [CODE], and nothing anywhere else.
 */
class TestServer :
    TestSyncStore(SyncStore.HomeServer),
    HomeServerPairing {
    override val copies: CopyStore? = null

    override fun read(scanned: String): PairingCode? =
        scanned.takeIf { it.startsWith(ADDRESS) }?.let { PairingCode(ADDRESS, it.substringAfter('#')) }

    override fun isAtHome(address: String): Boolean = "192.168." in address

    override suspend fun pair(
        address: String,
        code: String,
    ): PairingResult =
        when {
            address.startsWith("http://") && !isAtHome(address) -> PairingResult.BadAddress(Reason.NeedsHttps)
            address !in ADDRESS -> PairingResult.Unreachable
            code != CODE -> PairingResult.WrongCode
            else -> PairingResult.Paired("server-1", ADDRESS)
        }

    companion object {
        const val ADDRESS = "http://192.168.1.10:5467"
        const val CODE = "ABCD-EFGH"
    }
}

/** What the scanner finds, and whether Android lets Liora into the home network. */
class TestServerScreens : HomeServerScreens {
    var scanned: ScannedCode = ScannedCode.Found("${TestServer.ADDRESS}/pair#${TestServer.CODE}")
    var allowed = false

    /** What the user answers when Android asks. */
    var answer = true
    var asked = 0

    override suspend fun scanCode() = scanned

    override fun mayReachHome() = allowed

    override suspend fun askToReachHome(orSettings: Boolean): Boolean {
        asked++
        allowed = answer
        return answer
    }
}

/** A store in memory, in place of Google Drive's; [failure] is thrown by the next syncs while it's set. */
open class TestSyncStore(
    override val store: SyncStore = SyncStore.GoogleDrive,
) : SyncStoreAccess {
    val batches: MutableList<ByteArray> = CopyOnWriteArrayList()
    val forgotten: MutableList<String> = CopyOnWriteArrayList()
    open val copies: CopyStore? = TestCopies()

    @Volatile
    var failure: Exception? = null

    override fun open(account: String): SyncBackend =
        object : SyncBackend {
            override val copies = this@TestSyncStore.copies

            override suspend fun push(
                deviceId: String,
                batch: ByteArray,
            ) {
                batches += batch
            }

            override suspend fun pull(
                deviceId: String,
                cursor: String?,
            ): PulledBatches {
                failure?.let { throw it }
                return PulledBatches(emptyList(), cursor)
            }

            override suspend fun putBlob(
                name: String,
                bytes: ByteArray,
            ) = Unit

            override suspend fun getBlob(name: String): ByteArray? = null

            override suspend fun usedBytes(): Long = USED_BYTES
        }

    override suspend fun forget(account: String) {
        forgotten += account
    }
}

/** Dated copies in memory; [failure] is thrown by looking at them while it's set. */
class TestCopies : CopyStore {
    val all: MutableList<Pair<DatedCopy, ByteArray>> = CopyOnWriteArrayList()

    @Volatile
    var failure: Exception? = null

    override suspend fun copies(): List<DatedCopy> {
        failure?.let { throw it }
        return all.map { (copy, _) -> copy }
    }

    override suspend fun read(id: String): ByteArray? = all.firstOrNull { (copy, _) -> copy.id == id }?.second

    override suspend fun add(
        madeAt: Instant,
        fingerprint: String,
        counts: CopyCounts,
        content: ByteArray,
    ) {
        all += DatedCopy("copy-$madeAt", madeAt, fingerprint, counts) to content
    }

    override suspend fun delete(id: String) {
        all.removeAll { (copy, _) -> copy.id == id }
    }
}

/** Health Connect in memory: there but not allowed until its permission screen is "shown". */
class TestHealthStore : HealthStore {
    @Volatile
    var access = HealthAccess(HealthAvailability.Available)
    val sessions: MutableMap<String, HealthSession> = ConcurrentHashMap()

    @Volatile
    var readings: List<BodyReading> = emptyList()

    override suspend fun access() = access

    override suspend fun writeSessions(sessions: List<HealthSession>) {
        sessions.forEach { this.sessions[it.id] = it }
    }

    override suspend fun deleteSessions(ids: List<String>) {
        ids.forEach { sessions.remove(it) }
    }

    override suspend fun readings(cursor: String?): HealthReadings =
        HealthReadings(readings.also { readings = emptyList() }, "read")

    override suspend fun revoke() {
        access = HealthAccess(HealthAvailability.Available)
    }

    companion object {
        val ALLOWED = HealthAccess(HealthAvailability.Available, writeWorkouts = true, readBody = true)
    }
}
