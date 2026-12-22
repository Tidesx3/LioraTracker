package app.liora.core.data

import app.liora.core.common.Hlc
import app.liora.core.common.HybridLogicalClock
import app.liora.core.common.IdGenerator
import app.liora.core.data.backup.DatedCopies
import app.liora.core.data.backup.ExportFiles
import app.liora.core.data.backup.OfflineBackupRepository
import app.liora.core.data.backup.OfflineChangeTracker
import app.liora.core.data.backup.OfflineCopyRepository
import app.liora.core.data.backup.SyncedTables
import app.liora.core.data.body.ImportedPhoto
import app.liora.core.data.body.OfflineBodyRepository
import app.liora.core.data.body.OfflineProgressPhotoRepository
import app.liora.core.data.body.PhotoStorage
import app.liora.core.data.exercise.OfflineExerciseRepository
import app.liora.core.data.gym.OfflineGymProfileRepository
import app.liora.core.data.progression.OfflineProgressionRepository
import app.liora.core.data.routine.OfflineRoutineRepository
import app.liora.core.data.settings.OfflineSettingsRepository
import app.liora.core.data.sync.DeviceIdentity
import app.liora.core.data.sync.NEWEST_MERGED_HLC
import app.liora.core.data.sync.OfflineSyncRepository
import app.liora.core.data.sync.PulledBatches
import app.liora.core.data.sync.SyncBackend
import app.liora.core.data.sync.SyncEngine
import app.liora.core.data.sync.SyncScheduler
import app.liora.core.data.sync.SyncStamper
import app.liora.core.data.sync.SyncStoreAccess
import app.liora.core.data.workout.LocalRestTimerRepository
import app.liora.core.data.workout.OfflineActiveWorkoutRepository
import app.liora.core.data.workout.OfflineWorkoutHistoryRepository
import app.liora.core.database.LioraDatabase
import app.liora.core.database.TransactionRunner
import app.liora.core.database.inMemoryLioraDatabase
import app.liora.core.database.model.ExerciseEntity
import app.liora.core.database.model.NO_STORE
import app.liora.core.database.model.SyncMetadata
import app.liora.core.domain.GymProfiles
import app.liora.core.model.DistanceUnit
import app.liora.core.model.Equipment
import app.liora.core.model.ExerciseCategory
import app.liora.core.model.ExerciseDraft
import app.liora.core.model.Mass
import app.liora.core.model.MeasurementType
import app.liora.core.model.Muscle
import app.liora.core.model.PhotoPose
import app.liora.core.model.ProgressionRule
import app.liora.core.model.RepRange
import app.liora.core.model.Routine
import app.liora.core.model.RoutineExercise
import app.liora.core.model.RoutineSet
import app.liora.core.model.SetType
import app.liora.core.model.SyncStore
import app.liora.core.model.TrackingType
import app.liora.core.model.Units
import app.liora.core.model.WeightUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * One phone's database and everything that writes to it, for tests that move data from phone to phone.
 * [files] is where it saves backups; [restarted] is the same phone after its process restarted.
 */
internal class TestPhone(
    private val name: String,
    val clock: TestClock = TestClock(),
    private val files: ExportFiles = NoFiles,
    val database: LioraDatabase = inMemoryLioraDatabase(),
    val storage: FakePhotos = FakePhotos(),
) {
    val transactions = TransactionRunner(database)
    private val ids = IdGenerator(clock)
    val meta = database.localMetaDao()
    val stamper =
        SyncStamper(HybridLogicalClock(clock, seen = { meta.get(NEWEST_MERGED_HLC)?.let(Hlc::parse) }) { name }, clock)
    val exercises = OfflineExerciseRepository(database.exerciseDao(), transactions, ids, stamper)
    val routines = OfflineRoutineRepository(database.routineDao(), transactions, ids, stamper)
    private val restTimer = LocalRestTimerRepository(meta, clock)
    val settings = OfflineSettingsRepository(database.preferenceDao(), transactions, stamper)
    val gyms =
        OfflineGymProfileRepository(database.gymProfileDao(), meta, settings, transactions, ids, stamper)
    val workouts =
        OfflineActiveWorkoutRepository(
            database.workoutDao(),
            database.exerciseDao(),
            routines,
            OfflineProgressionRepository(
                database.workoutDao(),
                database.exerciseDao(),
                routines,
                gyms,
                settings,
                clock,
            ),
            restTimer,
            transactions,
            ids,
            stamper,
        )
    val history =
        OfflineWorkoutHistoryRepository(
            database.workoutDao(),
            database.exerciseDao(),
            routines,
            restTimer,
            transactions,
            ids,
            stamper,
        )
    val body = OfflineBodyRepository(database.measurementDao(), transactions, ids, stamper, clock)
    val photos = OfflineProgressPhotoRepository(database.progressPhotoDao(), storage, ids, stamper, clock)
    val tables = SyncedTables(database.backupDao(), database.exerciseDao(), meta, stamper)
    val backups = OfflineBackupRepository(tables, files, storage, transactions, clock)
    val changes = OfflineChangeTracker(tables, storage, transactions, stamper, clock)
    val sync =
        SyncEngine(
            tables,
            database.syncDao(),
            meta,
            DeviceIdentity(meta, ids),
            storage,
            transactions,
            clock,
        )

    val dated = DatedCopies(tables, meta, transactions, clock) { ZONE }

    /** Syncing with [stores], as the app does it. */
    fun syncing(
        stores: List<SyncStoreAccess>,
        scheduler: SyncScheduler = FakeScheduler(),
    ) = OfflineSyncRepository(sync, dated, stores, scheduler, meta, database.syncDao(), clock)

    /** Going back to earlier copies, in [stores] or files. */
    fun copies(stores: List<SyncStoreAccess> = emptyList()) =
        OfflineCopyRepository(
            stores,
            syncing(stores),
            tables,
            files,
            storage,
            meta,
            stamper,
            transactions,
            clock,
        )

    init {
        // Every phone has the built-in catalog.
        runBlocking {
            database.exerciseDao().upsertExercises(
                listOf(
                    ExerciseEntity(
                        id = SQUAT,
                        name = "Squat",
                        trackingType = TrackingType.WeightReps,
                        equipment = Equipment.Barbell,
                        category = ExerciseCategory.Strength,
                        primaryMuscles = setOf(Muscle.Quadriceps),
                        secondaryMuscles = emptySet(),
                        instructions = emptyList(),
                        imagePaths = emptyList(),
                        isCustom = false,
                        variationOf = null,
                        notes = null,
                        rank = 1,
                        sync = SyncMetadata(createdAt = 0, hlc = "0000000000000:0000:seed", dirty = NO_STORE),
                    ),
                ),
            )
        }
    }

    /** This phone after Android ended its process: the same database and files, everything else new. */
    fun restarted() = TestPhone(name, clock, files, database, storage)

    /** What both phones show is the same. */
    suspend fun assertSameAs(other: TestPhone) {
        assertEquals(history.workouts.first(), other.history.workouts.first())
        assertEquals(routines.folders.first(), other.routines.folders.first())
        assertEquals(routines.routines.first(), other.routines.routines.first())
        assertEquals(exercises.observeExercises("de").first(), other.exercises.observeExercises("de").first())
        // Measurements of the same moment come in no particular order.
        assertEquals(
            body.measurements.first().toSet(),
            other.body.measurements
                .first()
                .toSet(),
        )
        assertEquals(gyms.profiles.first(), other.gyms.profiles.first())
        assertEquals(settings.current(), other.settings.current())
        assertEquals(
            photos.photos.first().map { it.copy(path = "") },
            other.photos.photos
                .first()
                .map { it.copy(path = "") },
        )
    }

    /**
     * A routine in a folder, two finished workouts and a deleted one, one in progress, body
     * measurements, a photo, a gym, settings, and a built-in exercise archived.
     */
    suspend fun trainForAWhile() {
        settings.update { it.copy(rpe = true, units = Units(WeightUnit.Pound, DistanceUnit.Mile)) }
        gyms.save(GymProfiles.standard(WeightUnit.Pound, name = "Studio Nord"))
        exercises.setArchived(SQUAT, archived = true)
        pushDay(pushRoutine())
        legDay()

        clock.advance(1.days)
        workouts.startEmptyWorkout()
        workouts.rename("Deleted")
        workouts.finish()
        history.delete(
            history.workouts
                .first()
                .single { it.name == "Deleted" }
                .id,
        )

        body.saveDay(
            LocalDate(2026, 9, 29),
            mapOf(MeasurementType.Bodyweight to 82.5, MeasurementType.Waist to 0.84),
            ZONE,
        )
        photos.add("front.jpg", PhotoPose.Front)
        clock.advance(1.days)
        // Still going when the data leaves the phone.
        workouts.startEmptyWorkout()
    }

    /** A routine in a folder with a custom exercise; returns its id. */
    private suspend fun pushRoutine(): String {
        val legPress =
            exercises.createCustom(
                ExerciseDraft(
                    name = "Beinpresse Studio Nord",
                    trackingType = TrackingType.WeightReps,
                    equipment = Equipment.Machine,
                    primaryMuscles = setOf(Muscle.Quadriceps),
                    notes = "Sitz auf 4",
                ),
            )
        exercises.setLoadStep(legPress, Mass(2.5))
        val folder = routines.createFolder("PPL")
        // A rotation, which comes back from a backup too.
        routines.setRotation(folder, true)
        routines.save(
            Routine(
                id = "push",
                name = "Push",
                folderId = folder,
                notes = "Schwer",
                exercises =
                    listOf(
                        RoutineExercise(
                            id = "push-press",
                            exerciseId = legPress,
                            restSeconds = 90,
                            notes = "Langsam",
                            sets =
                                listOf(
                                    RoutineSet("w", SetType.Warmup, Mass(40.0), RepRange(10)),
                                    RoutineSet("s1", weight = Mass(80.0), reps = RepRange(8, 12)),
                                ),
                            // Its sets aim for reps (aimReps), which come back from a backup too.
                            progression = ProgressionRule.DoubleProgression,
                        ),
                    ),
            ),
        )
        return "push"
    }

    private suspend fun pushDay(routineId: String) {
        val workout = workouts.startFromRoutine(routineId)
        for (set in workout.exercises.single().sets) {
            clock.advance(5.minutes)
            logger().updateSet(set.id) { copy(reps = reps ?: 9, rpe = 8.5) }
            logger().completeSet(set.id)
        }
        workouts.finish()
    }

    private suspend fun legDay() {
        clock.advance(1.days)
        workouts.startEmptyWorkout()
        workouts.rename("Legs")
        workouts.editor.addExercises(listOf(SQUAT))
        val squatSet =
            workouts.activeWorkout
                .first()!!
                .exercises
                .single()
                .sets
                .first()
        logger().updateSet(squatSet.id) { copy(weight = Mass(100.0), reps = 5) }
        logger().completeSet(squatSet.id)
        workouts.finish()
    }

    private fun logger() = workouts.sets

    companion object {
        val ZONE = TimeZone.of("Europe/Berlin")
        const val SQUAT = "fedb.Squat"
    }
}

/** Images as bytes in memory, under the paths the real storage would give them. */
internal class FakePhotos : PhotoStorage {
    val files = mutableMapOf<String, ByteArray>()
    val restored = mutableListOf<String>()

    override suspend fun import(
        source: String,
        id: String,
    ): ImportedPhoto {
        val path = "/photos/$id.jpg"
        files[path] = source.encodeToByteArray()
        return ImportedPhoto(path, takenAt = null)
    }

    override suspend fun delete(path: String) {
        files -= path
    }

    override suspend fun read(path: String): ByteArray? = files[path]

    override suspend fun restore(
        id: String,
        bytes: ByteArray,
    ): String {
        restored += id
        return "/photos/$id.jpg".also { files[it] = bytes }
    }
}

internal class TestClock(
    var now: Instant = START,
) : Clock {
    override fun now() = now

    fun advance(by: Duration) {
        now += by
    }

    companion object {
        val START: Instant = Instant.parse("2026-09-28T16:00:00Z")
    }
}

/** For phones that never save files. */
private object NoFiles : ExportFiles {
    override suspend fun writeText(
        destination: String,
        text: String,
    ) = error("No files here")

    override suspend fun readText(source: String) = error("No files here")

    override suspend fun writeArchive(
        destination: String,
        entries: suspend app.liora.core.data.backup.ArchiveWriter.() -> Unit,
    ) = error("No files here")

    override suspend fun readArchive(
        source: String,
        names: Set<String>,
        onEntry: suspend (name: String, bytes: ByteArray) -> Unit,
    ) = error("No files here")
}

/** One sync with Google Drive, the store most tests need. */
internal suspend fun SyncEngine.sync(backend: SyncBackend) = sync(SyncStore.GoogleDrive, backend)

/** A store in memory: batches in the order they came, the cursor counting them. */
internal class InMemoryStore : SyncBackend {
    val batches = mutableListOf<Pair<String, ByteArray>>()
    override val copies = InMemoryCopies()
    val blobs = mutableMapOf<String, ByteArray>()
    var beforePush: suspend () -> Unit = {}
    var beforeGetBlob: () -> Unit = {}

    /** Snapshots handed over, when [wantsSnapshots] asks for them. */
    val snapshots = mutableListOf<Pair<String, ByteArray>>()
    var wantsSnapshots = false

    override suspend fun push(
        deviceId: String,
        batch: ByteArray,
    ) {
        beforePush()
        batches += deviceId to batch
    }

    override suspend fun pull(
        deviceId: String,
        cursor: String?,
    ): PulledBatches {
        val from = cursor?.toInt() ?: 0
        val theirs = batches.drop(from).filter { it.first != deviceId }.map { it.second }
        return PulledBatches(theirs, batches.size.toString())
    }

    override suspend fun putBlob(
        name: String,
        bytes: ByteArray,
    ) {
        blobs[name] = bytes
    }

    override suspend fun getBlob(name: String): ByteArray? {
        beforeGetBlob()
        return blobs[name]
    }

    override suspend fun usedBytes(): Long =
        batches.sumOf { it.second.size.toLong() } + blobs.values.sumOf { it.size.toLong() }

    override suspend fun wantsSnapshot(deviceId: String) = wantsSnapshots

    override suspend fun putSnapshot(
        deviceId: String,
        snapshot: ByteArray,
    ) {
        snapshots += deviceId to snapshot
    }
}
