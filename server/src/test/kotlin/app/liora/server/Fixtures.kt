package app.liora.server

import app.liora.core.data.backup.BackupRepository
import app.liora.core.data.backup.ExportFiles
import app.liora.core.data.body.BodyRepository
import app.liora.core.data.body.ImportedPhoto
import app.liora.core.data.body.PhotoStorage
import app.liora.core.data.body.ProgressPhotoRepository
import app.liora.core.data.dataModule
import app.liora.core.data.routine.RoutineRepository
import app.liora.core.data.seed.ExerciseSeedSource
import app.liora.core.data.sync.PairingResult
import app.liora.core.data.sync.SyncOutcome
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.sync.SyncScheduler
import app.liora.core.data.sync.SyncStoreAccess
import app.liora.core.data.workout.ActiveWorkoutRepository
import app.liora.core.data.workout.WorkoutHistoryRepository
import app.liora.core.database.LioraDatabase
import app.liora.core.database.jvmDatabaseModule
import app.liora.core.model.Mass
import app.liora.core.model.MeasurementType
import app.liora.core.model.PhotoPose
import app.liora.core.model.Routine
import app.liora.core.model.SyncStore
import app.liora.server.http.liora
import app.liora.server.liora.JvmExportFiles
import app.liora.sync.server.HomeServerAccess
import io.ktor.client.HttpClient
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** What the test client's requests go to. */
const val ADDRESS = "http://localhost"

class TestClock(
    @Volatile var now: Instant = Instant.parse("2026-12-22T17:00:00Z"),
) : Clock {
    override fun now() = now

    fun advance(by: Duration) {
        now += by
    }
}

/** Runs [test] with a folder of its own, gone afterwards. */
@OptIn(ExperimentalPathApi::class)
inline fun inFolder(test: (Path) -> Unit) {
    val folder = createTempDirectory("liora")
    try {
        test(folder)
    } finally {
        folder.deleteRecursively()
    }
}

/** A running server on a folder of its own, and what talks to it. */
fun withServer(
    clock: TestClock = TestClock(),
    snapshotAfter: Int = 100,
    download: suspend (url: String) -> ByteArray? = { null },
    test: suspend ApplicationTestBuilder.(LioraServer) -> Unit,
) = inFolder { folder ->
    LioraServer(ServerConfig(folder), clock, snapshotAfter, { TimeZone.UTC }, download).use { server ->
        testApplication {
            application { liora(server) }
            server.start()
            test(server)
        }
    }
}

/** Waits for what the server does by itself after answering. */
suspend fun eventually(check: suspend () -> Boolean) =
    withTimeout(20.seconds) {
        while (!check()) delay(20)
    }

/** The app's own data layer, as on a phone, syncing with whichever server [http] leads to. */
class Phone(
    private val name: String,
    var http: HttpClient?,
    clock: Clock,
) : AutoCloseable {
    val images = mutableMapOf<String, ByteArray>()
    private val koin =
        koinApplication {
            allowOverride(true)
            modules(
                dataModule(),
                jvmDatabaseModule(file = null),
                module {
                    single<Clock> { clock }
                    single<ExerciseSeedSource> { ExerciseSeedSource { error("Phones here have no catalog") } }
                    single<PhotoStorage> { MemoryPhotos(images) }
                    single<ExportFiles> { JvmExportFiles() }
                    single<SyncScheduler> { NoScheduler }
                    single<SyncStoreAccess> { CurrentAccess() }
                },
            )
        }.koin
    val access: HomeServerAccess
        get() = HomeServerAccess(checkNotNull(http) { "$name has no network" }, koin.get(), koin.get()) { name }
    val sync: SyncRepository = koin.get()
    val history: WorkoutHistoryRepository = koin.get()
    val routines: RoutineRepository = koin.get()
    val body: BodyRepository = koin.get()
    val photos: ProgressPhotoRepository = koin.get()
    val backups: BackupRepository = koin.get()
    private val workouts: ActiveWorkoutRepository = koin.get()

    /** Pairs with the server by the code its page shows, and connects like the app does. */
    suspend fun pair(server: LioraServer) {
        val paired = assertIs<PairingResult.Paired>(access.pair(ADDRESS, server.pairingCode.show().text))
        sync.connect(SyncStore.HomeServer, paired.server, shownAs = paired.address)
    }

    suspend fun sync(): SyncOutcome = sync.sync(SyncStore.HomeServer)

    suspend fun syncs() = assertEquals(SyncOutcome.Done, sync())

    suspend fun state() = sync.state(SyncStore.HomeServer).first()

    suspend fun train(name: String) {
        workouts.startEmptyWorkout()
        workouts.rename(name)
        workouts.finish()
    }

    suspend fun weighIn(
        day: LocalDate,
        kilograms: Double,
    ) = body.saveDay(day, mapOf(MeasurementType.Bodyweight to Mass(kilograms).kilograms), TimeZone.UTC)

    suspend fun save(routine: Routine) = routines.save(routine)

    suspend fun photograph(content: String) = photos.add(content, PhotoPose.Front)

    suspend fun workoutNames(): Set<String?> =
        history.workouts
            .first()
            .map { it.name }
            .toSet()

    override fun close() {
        koin.get<LioraDatabase>().close()
        koin.close()
    }

    /** Over the network the phone is in now. */
    private inner class CurrentAccess : SyncStoreAccess {
        override val store = SyncStore.HomeServer

        override fun open(account: String) = access.open(account)

        override suspend fun forget(account: String) = access.forget(account)
    }
}

/** Photos' images in memory; what's "photographed" is the image's content. */
private class MemoryPhotos(
    private val images: MutableMap<String, ByteArray>,
) : PhotoStorage {
    override suspend fun import(
        source: String,
        id: String,
    ): ImportedPhoto {
        images[id] = source.encodeToByteArray()
        return ImportedPhoto(id, takenAt = null)
    }

    override suspend fun delete(path: String) {
        images -= path
    }

    override suspend fun read(path: String): ByteArray? = images[path]

    override suspend fun restore(
        id: String,
        bytes: ByteArray,
    ): String {
        images[id] = bytes
        return id
    }
}

/** Tests sync by hand. */
private object NoScheduler : SyncScheduler {
    override fun running(store: SyncStore) = MutableStateFlow(false)

    override fun start(store: SyncStore) = Unit

    override suspend fun syncNow(store: SyncStore) = Unit

    override fun stop(store: SyncStore) = Unit
}
