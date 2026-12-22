package app.liora.server.liora

import app.liora.core.common.IdGenerator
import app.liora.core.data.backup.BackupRepository
import app.liora.core.data.backup.ChangeTracker
import app.liora.core.data.backup.ChangedThing
import app.liora.core.data.backup.CopyPart
import app.liora.core.data.backup.CopyRepository
import app.liora.core.data.backup.ExportFiles
import app.liora.core.data.body.BodyRepository
import app.liora.core.data.body.PhotoStorage
import app.liora.core.data.body.ProgressPhotoRepository
import app.liora.core.data.dataModule
import app.liora.core.data.exercise.ExerciseRepository
import app.liora.core.data.gym.GymProfileRepository
import app.liora.core.data.importing.ImportRepository
import app.liora.core.data.importing.RoutineImportRepository
import app.liora.core.data.progression.ProgressionRepository
import app.liora.core.data.routine.RoutineRepository
import app.liora.core.data.seed.ExerciseCatalogSeeder
import app.liora.core.data.seed.ExerciseSeedSource
import app.liora.core.data.settings.SettingsRepository
import app.liora.core.data.sync.SyncOutcome
import app.liora.core.data.sync.SyncRepository
import app.liora.core.data.sync.SyncScheduler
import app.liora.core.data.sync.SyncStoreAccess
import app.liora.core.data.workout.WeekProgressRepository
import app.liora.core.data.workout.WorkoutHistoryRepository
import app.liora.core.database.LioraDatabase
import app.liora.core.database.jvmDatabaseModule
import app.liora.core.model.SyncStore
import app.liora.server.store.BatchStore
import app.liora.server.store.StoreAccess
import app.liora.server.store.StorePhotos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.slf4j.LoggerFactory
import java.nio.file.Path
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

/**
 * Liora itself, on the server: the app's own data layer over a database of its own, in [database] (null: in
 * memory). It keeps in step with [batches] like any device, so everything the phones know is here to read, back up
 * and change.
 */
class ServerLiora(
    database: Path?,
    private val batches: BatchStore,
    clock: Clock,
    zone: () -> TimeZone,
) : AutoCloseable {
    private val queue = SyncQueue()
    private val koin: Koin =
        koinApplication {
            allowOverride(true)
            modules(
                dataModule(),
                jvmDatabaseModule(database),
                module {
                    single<Clock> { clock }
                    single<ExerciseSeedSource> { ExerciseSeedSource { resource("/seed/exercises.json") } }
                    single<PhotoStorage> { StorePhotos(batches, zone) }
                    single<ExportFiles> { JvmExportFiles() }
                    single<SyncScheduler> { queue }
                    single<SyncStoreAccess> { StoreAccess(batches) }
                },
            )
        }.koin

    val sync: SyncRepository = koin.get()
    val backups: BackupRepository = koin.get()
    val copies: CopyRepository = koin.get()
    val changes: ChangeTracker = koin.get()
    val history: WorkoutHistoryRepository = koin.get()
    val routines: RoutineRepository = koin.get()
    val routineImports: RoutineImportRepository = koin.get()
    val imports: ImportRepository = koin.get()
    val exercises: ExerciseRepository = koin.get()
    val progression: ProgressionRepository = koin.get()
    val week: WeekProgressRepository = koin.get()
    val body: BodyRepository = koin.get()
    val photos: ProgressPhotoRepository = koin.get()
    val images: PhotoStorage = koin.get()
    val gyms: GymProfileRepository = koin.get()
    val settings: SettingsRepository = koin.get()
    val ids: IdGenerator = koin.get()

    /** Fills the exercise catalog and starts keeping in step with the store, for as long as [scope] lives. */
    fun start(scope: CoroutineScope) =
        scope.launch {
            koin.get<ExerciseCatalogSeeder>().seedIfNeeded()
            // Another store than last time (someone removed it) gets everything that's here again.
            sync.connect(SyncStore.HomeServer, batches.id)
            queue.runAll { catchUp() }
        }

    /** Reads what's new in the store, now that a device added to it. */
    suspend fun somethingNew() = queue.syncNow(SyncStore.HomeServer)

    /** [things] with every exercise's name: a change of its note or rest only knows which one it was. */
    suspend fun named(
        things: List<ChangedThing>,
        language: String,
    ): List<ChangedThing> {
        if (things.none { it.part == CopyPart.Exercises && it.name == null }) return things
        val names = exercises.observeExercises(language).first().associate { it.id to it.name }
        return things.map { if (it.part == CopyPart.Exercises) it.copy(name = it.name ?: names[it.id]) else it }
    }

    /** One sync. Whatever goes wrong with it, the next batch gets its chance. */
    private suspend fun catchUp() {
        try {
            if (sync.sync(SyncStore.HomeServer) == SyncOutcome.TryLater) {
                log.warn("The store couldn't be read; trying again in a minute")
                delay(1.minutes)
                queue.syncNow(SyncStore.HomeServer)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            log.error("Reading what's new failed", e)
        }
    }

    override fun close() {
        koin.get<LioraDatabase>().close()
        koin.close()
    }

    private companion object {
        val log = LoggerFactory.getLogger(ServerLiora::class.java)
    }
}

/** Runs the syncs asked for one after the other. Asking while one runs has another follow it. */
private class SyncQueue : SyncScheduler {
    private val asked = Channel<Unit>(Channel.CONFLATED)
    private val running = MutableStateFlow(false)

    override fun running(store: SyncStore) = running

    override fun start(store: SyncStore) = Unit

    override suspend fun syncNow(store: SyncStore) {
        asked.trySend(Unit)
    }

    override fun stop(store: SyncStore) = Unit

    suspend fun runAll(sync: suspend () -> Unit) {
        while (true) {
            asked.receive()
            running.value = true
            try {
                sync()
            } finally {
                running.value = false
            }
        }
    }
}

/** A text file the server carries. */
internal suspend fun resource(path: String): String =
    withContext(Dispatchers.IO) {
        val stream = checkNotNull(ServerLiora::class.java.getResourceAsStream(path)) { "$path is missing" }
        stream.bufferedReader().use { it.readText() }
    }
