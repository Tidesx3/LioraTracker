package app.liora.core.data

import app.liora.core.data.backup.BackupJson
import app.liora.core.data.backup.CopyGoneException
import app.liora.core.data.backup.CopyPart
import app.liora.core.data.backup.PartChanges
import app.liora.core.data.backup.RowSelection
import app.liora.core.data.sync.SyncUnreachableException
import app.liora.core.database.model.LocalMetaEntity
import app.liora.core.model.Mass
import app.liora.core.model.MeasurementType
import app.liora.core.model.PhotoPose
import app.liora.core.model.RepRange
import app.liora.core.model.Routine
import app.liora.core.model.RoutineExercise
import app.liora.core.model.RoutineSet
import app.liora.core.model.SyncStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** Dated copies in the store, and going back to one: what was changed since returns, on every device. */
class CopyRepositoryTest {
    private val clock = TestClock()
    private val files = InMemoryFiles()
    private val phone = TestPhone("phone", clock, files)
    private val tablet = TestPhone("tablet", clock, files)
    private val drive = InMemoryStore()
    private val stores = listOf(FakeAccess(DRIVE, drive))
    private val phoneSync = phone.syncing(stores)
    private val tabletSync = tablet.syncing(stores)
    private val copies = phone.copies(stores)

    @AfterTest
    fun tearDown() {
        phone.database.close()
        tablet.database.close()
    }

    @Test
    fun whatAnotherDeviceBrokeGoesBackEverywhere() =
        runTest {
            trainAndCopy()
            val push = phone.routines.get("push")!!
            val workouts = phone.history.workouts.first()

            breakThings()
            sync()
            assertEquals(
                1,
                phone.history.workouts
                    .first()
                    .size,
            )
            // Made after the copy, here and there.
            phone.body.saveDay(LocalDate(2026, 10, 2), mapOf(MeasurementType.Bodyweight to 83.0), TestPhone.ZONE)

            val copy = copies.look(DRIVE, copies.copies(DRIVE).single())
            assertEquals(2, copy.counts.workouts)
            assertEquals(
                listOf(
                    PartChanges(CopyPart.Workouts, changed = 1, back = 1),
                    PartChanges(CopyPart.Routines, changed = 1),
                    PartChanges(CopyPart.Folders, changed = 1),
                    PartChanges(CopyPart.Settings, changed = 1),
                ),
                copy.changes,
            )
            // Looking changes nothing.
            assertEquals(
                1,
                phone.history.workouts
                    .first()
                    .size,
            )

            assertEquals(0, copies.goBack(copy))
            assertEquals(push, phone.routines.get("push"))
            assertEquals(workouts, phone.history.workouts.first())
            // What came after stays.
            assertNotNull(phone.routines.get("agents"))
            assertEquals(
                3,
                phone.body.measurements
                    .first()
                    .size,
            )
            assertEquals(emptyList(), copies.look(DRIVE, copies.copies(DRIVE).single()).changes)

            // It wins over the change it undoes on the device that made it, too.
            sync()
            phone.assertSameAs(tablet)
            assertEquals(push, tablet.routines.get("push"))
        }

    @Test
    fun goingBackCanBeUndone() =
        runTest {
            trainAndCopy()
            breakThings()
            sync()
            val broken = phone.state()

            assertNull(copies.wentBack.first())
            val copy = copies.look(DRIVE, copies.copies(DRIVE).single())
            clock.advance(1.hours)
            copies.goBack(copy)
            assertNotEquals(broken, phone.state())
            val wentBack = copies.wentBack.first()!!
            assertEquals(clock.now(), wentBack.at)
            assertEquals(copy.madeAt, wentBack.to)

            clock.advance(1.hours)
            val before = copies.lookBefore()!!
            assertTrue(before.undoes)
            // The workout that came back is deleted again.
            assertEquals(PartChanges(CopyPart.Workouts, changed = 1, deleted = 1), before.changes.first())
            copies.goBack(before)
            assertEquals(broken, phone.state())
            assertNull(copies.wentBack.first())
            assertNull(copies.lookBefore())
            sync()
            phone.assertSameAs(tablet)
        }

    @Test
    fun anUndoIsKeptForAMonth() =
        runTest {
            trainAndCopy()
            breakThings()
            sync()
            copies.goBack(copies.look(DRIVE, copies.copies(DRIVE).single()))

            clock.advance(29.days)
            copies.forgetOldUndo()
            assertNotNull(copies.lookBefore())
            clock.advance(2.days)
            copies.forgetOldUndo()
            assertNull(copies.wentBack.first())
            assertNull(copies.lookBefore())
        }

    @Test
    fun aDeletedPhotoComesBackWithItsImage() =
        runTest {
            trainAndCopy()
            val photo =
                phone.photos.photos
                    .first()
                    .single()
            phone.photos.delete(photo.id)
            val second = phone.photos.add("side.jpg", PhotoPose.Side)!!.id
            assertNull(phone.storage.files[photo.path])

            val copy = copies.look(DRIVE, copies.copies(DRIVE).single())
            assertEquals(listOf(PartChanges(CopyPart.Photos, back = 1)), copy.changes)
            assertEquals(0, copies.goBack(copy))
            assertEquals(
                setOf(photo.id, second),
                phone.photos.photos
                    .first()
                    .map { it.id }
                    .toSet(),
            )
            assertContentEquals("front.jpg".encodeToByteArray(), phone.storage.files[photo.path])
        }

    @Test
    fun aPhotoWhoseImageIsGoneStaysAway() =
        runTest {
            trainAndCopy()
            phone.photos.delete(
                phone.photos.photos
                    .first()
                    .single()
                    .id,
            )
            drive.blobs.clear()

            assertEquals(1, copies.goBack(copies.look(DRIVE, copies.copies(DRIVE).single())))
            assertEquals(emptyList(), phone.photos.photos.first())
        }

    @Test
    fun aBackupFileCanBeGoneBackToAsWell() =
        runTest {
            phone.trainForAWhile()
            phone.backups.backUp(BACKUP)
            val saved = phone.state()
            val photo =
                phone.photos.photos
                    .first()
                    .single()
            phone.photos.delete(photo.id)
            phone.routines.delete("push")
            phone.history.delete(
                phone.history.workouts
                    .first()
                    .first()
                    .id,
            )

            // No store: the file and the undo are all it takes.
            val offline = phone.copies()
            val contents = phone.backups.read(BACKUP)
            // Restoring keeps the newer version of everything, so it brings nothing back.
            assertEquals(0, phone.backups.restore(contents))
            offline.goBack(offline.look(contents))
            assertEquals(saved, phone.state())
            assertContentEquals("front.jpg".encodeToByteArray(), phone.storage.files[photo.path])
            assertNotNull(offline.lookBefore())
        }

    @Test
    fun aCopyFromBeforeRoutinesHadNotesLeavesThemAlone() =
        runTest {
            phone.trainForAWhile()
            phone.backups.backUp(BACKUP)
            val json =
                files.archives
                    .getValue(BACKUP)
                    .first { it.first == "liora.json" }
                    .second
            val older = json.decodeToString().replace(Regex("""\s*"note": "[^"]*",?"""), "")
            files.save("content://older.zip", older)
            assertTrue(older.length < json.size)

            phone.routines.setExerciseNote("push-press", "Quick")
            assertEquals(emptyList(), copies.look(phone.backups.read("content://older.zip")).changes)

            phone.routines.save(phone.routines.get("push")!!.copy(name = "Renamed"))
            copies.goBack(copies.look(phone.backups.read("content://older.zip")))
            val push = phone.routines.get("push")!!
            assertEquals("Push", push.name)
            assertEquals("Quick", push.exercises.single().note)
        }

    @Test
    fun nothingChangesWhenAnImageCantBeFetched() =
        runTest {
            trainAndCopy()
            phone.photos.delete(
                phone.photos.photos
                    .first()
                    .single()
                    .id,
            )
            phone.routines.delete("push")
            val copy = copies.look(DRIVE, copies.copies(DRIVE).single())
            val now = phone.state()

            drive.beforeGetBlob = { throw SyncUnreachableException("offline") }
            assertFailsWith<SyncUnreachableException> { copies.goBack(copy) }
            assertEquals(now, phone.state())
            assertNull(copies.wentBack.first())
        }

    @Test
    fun aCopyThatsGoneSaysSo() =
        runTest {
            trainAndCopy()
            val copy = copies.copies(DRIVE).single()
            drive.copies.delete(copy.id)
            assertFailsWith<CopyGoneException> { copies.look(DRIVE, copy) }

            phoneSync.disconnect(DRIVE)
            assertEquals(emptyList(), copies.copies(DRIVE))
            assertFailsWith<CopyGoneException> { copies.look(DRIVE, copy) }
        }

    @Test
    fun aCopyIsMadeWithTheDaysFirstSyncWhenSomethingChanged() =
        runTest {
            phoneSync.connect(DRIVE, ACCOUNT)
            tabletSync.connect(DRIVE, ACCOUNT)
            // Nothing on the phone yet, nothing to keep.
            phoneSync.sync(DRIVE)
            assertEquals(emptyList(), copies.copies(DRIVE))

            clock.advance(1.days)
            phone.trainForAWhile()
            sync()
            sync()
            assertEquals(1, copies.copies(DRIVE).size)

            // A day without a change needs none, on either device.
            clock.advance(1.days)
            sync()
            assertEquals(1, copies.copies(DRIVE).size)

            // Deleting adds no row, and is a change all the same.
            clock.advance(1.days)
            tablet.routines.delete("push")
            tabletSync.sync(DRIVE)
            sync()
            assertEquals(listOf(0, 1), copies.copies(DRIVE).map { it.counts.routines })
        }

    @Test
    fun oldCopiesAreThinnedOut() =
        runTest {
            phoneSync.connect(DRIVE, ACCOUNT)
            repeat(100) { day ->
                phone.body.saveDay(
                    LocalDate.fromEpochDays(LocalDate(2026, 9, 28).toEpochDays() + day),
                    mapOf(MeasurementType.Bodyweight to 80.0 + day / 10.0),
                    TestPhone.ZONE,
                )
                phoneSync.sync(DRIVE)
                clock.advance(1.days)
            }
            val counts = copies.copies(DRIVE).map { it.counts.measurements }
            // The last seven days, then the ends of weeks, then those of months: from 28 September to 5 January.
            assertEquals(listOf(100, 99, 98, 97, 96, 95, 94, 91, 84, 64, 34, 3), counts)
        }

    @Test
    fun whateverHappensGoingBackIsExactAndSoIsUndoingIt() =
        runTest {
            repeat(30) { seed ->
                val random = Random(seed)
                val there = TestPhone("there-$seed", clock, files)
                val store = InMemoryStore()
                val stores = listOf(FakeAccess(DRIVE, store))
                val sync = there.syncing(stores)
                val repository = there.copies(stores)
                sync.connect(DRIVE, ACCOUNT)
                there.trainForAWhile()
                repeat(6) { there.changeSomething(random) }
                // Backup files hold what's live, dated copies the deletions too.
                val file = "content://seed-$seed.zip"
                there.backups.backUp(file)
                sync.sync(DRIVE)
                val saved = there.state()
                val known = there.topLevelIds()

                repeat(8) { there.changeSomething(random) }
                sync.sync(DRIVE)
                val now = there.state()
                val new = there.topLevelIds() - known
                val copy =
                    if (seed % 2 == 0) {
                        repository.look(there.backups.read(file))
                    } else {
                        repository.look(DRIVE, repository.copies(DRIVE).last())
                    }
                assertEquals(0, repository.goBack(copy))
                assertEquals(new, there.topLevelIds() - known, "seed $seed: what came after stays")
                assertEquals(saved, there.state(without = new), "seed $seed: the rest is as it was")

                // With nothing changed but new things there's nothing to undo.
                val before = repository.lookBefore()
                assertEquals(copy.changes.isEmpty(), before == null)
                before?.let { repository.goBack(it) }
                assertEquals(now, there.state(), "seed $seed: undone")
                there.database.close()
            }
        }

    /** A phone in training, synced to Drive with its first dated copy, and a tablet that has it all. */
    private suspend fun trainAndCopy() {
        phoneSync.connect(DRIVE, ACCOUNT)
        tabletSync.connect(DRIVE, ACCOUNT)
        phone.trainForAWhile()
        sync()
        assertEquals(1, copies.copies(DRIVE).size)
        clock.advance(1.days)
    }

    /** Both ways, so each has what the other did. */
    private suspend fun sync() {
        tabletSync.sync(DRIVE)
        phoneSync.sync(DRIVE)
        tabletSync.sync(DRIVE)
    }

    /** A well-meant change from the tablet: the routine rewritten, workouts deleted and edited, a new routine. */
    private suspend fun breakThings() {
        // Only today's copy is the point here, not one of the mess.
        listOf(phone, tablet).forEach { it.meta.put(lookedToday(it)) }
        val push = tablet.routines.get("push")!!
        val press = push.exercises.single()
        tablet.routines.save(
            push.copy(
                name = "Push, optimized",
                exercises =
                    listOf(
                        press.copy(restSeconds = 30, sets = press.sets.drop(1)),
                        RoutineExercise(
                            id = "push-squat",
                            exerciseId = TestPhone.SQUAT,
                            sets = listOf(RoutineSet("squat-1", weight = Mass(200.0), reps = RepRange(20))),
                        ),
                    ),
            ),
        )
        tablet.routines.save(Routine(id = "agents", name = "Agent’s choice", exercises = listOf()))
        tablet.routines.renameFolder(
            tablet.routines.folders
                .first()
                .single()
                .id,
            "Renamed",
        )
        val (last, first) = tablet.history.workouts.first()
        tablet.history.delete(last.id)
        tablet.history.edit(first.id).rename("Not what it was")
        tablet.settings.update { it.copy(rpe = false) }
        clock.advance(5.minutes)
    }

    private fun lookedToday(device: TestPhone) =
        LocalMetaEntity(
            "sync_copy_day",
            device.clock
                .now()
                .toString()
                .substringBefore('T'),
        )

    /** One change of any kind, to anything there. */
    private suspend fun TestPhone.changeSomething(random: Random) {
        clock.advance(random.nextInt(1, 2_000).minutes)
        when (random.nextInt(10)) {
            in 0..2 -> {
                routines.routines
                    .first()
                    .randomOrNull(random)
                    ?.let { change(it, random) }
            }

            in 3..5 -> {
                history.workouts
                    .first()
                    .randomOrNull(random)
                    ?.let { change(it.id, random) }
            }

            else -> {
                changeTheRest(random)
            }
        }
    }

    private suspend fun TestPhone.change(
        workoutId: String,
        random: Random,
    ) {
        when (random.nextInt(3)) {
            0 -> history.delete(workoutId)
            1 -> history.edit(workoutId).rename("Renamed ${random.nextInt(9)}")
            else -> history.edit(workoutId).editor.addExercises(listOf(TestPhone.SQUAT))
        }
    }

    /** Photos, settings, weigh-ins. */
    private suspend fun TestPhone.changeTheRest(random: Random) {
        when (random.nextInt(4)) {
            0 -> {
                photos.photos
                    .first()
                    .randomOrNull(random)
                    ?.let { photos.delete(it.id) }
            }

            1 -> {
                photos.add("photo-${random.nextInt()}.jpg", PhotoPose.Back)
            }

            2 -> {
                settings.update { it.copy(rpe = !it.rpe) }
            }

            else -> {
                body.saveDay(
                    LocalDate(2026, 9, random.nextInt(25, 31)),
                    mapOf(
                        MeasurementType.Bodyweight to
                            if (random.nextInt(4) == 0) null else random.nextDouble(70.0, 90.0),
                    ),
                    TestPhone.ZONE,
                )
            }
        }
    }

    private suspend fun TestPhone.change(
        routine: Routine,
        random: Random,
    ) {
        when (random.nextInt(3)) {
            0 -> routines.delete(routine.id)
            1 -> routines.duplicate(routine.id, "Copy of ${routine.name}")
            else -> rearrange(routine, random)
        }
    }

    private suspend fun TestPhone.rearrange(
        routine: Routine,
        random: Random,
    ) {
        val exercises = routine.exercises.shuffled(random).drop(random.nextInt(2))
        val added =
            RoutineExercise(
                id = "added-${random.nextInt()}",
                exerciseId = TestPhone.SQUAT,
                sets = List(random.nextInt(4)) { RoutineSet("set-${random.nextInt()}", weight = Mass(60.0 + it)) },
            )
        this.routines.save(routine.copy(notes = "Note ${random.nextInt(9)}", exercises = exercises + added))
    }

    /** Everything live on this phone as text, but for which version of it it is; [without] some of it. */
    private suspend fun TestPhone.state(without: Set<String> = emptySet()): String {
        val all = transactions.inTransaction { tables.snapshot(RowSelection.Live, 0) { it } }.backup
        val some =
            all.copy(
                routines = all.routines.filter { it.id !in without },
                workouts = all.workouts.filter { it.id !in without },
                measurements = all.measurements.filter { it.id !in without }.sortedBy { it.id },
                photos = all.photos.filter { it.id !in without }.sortedBy { it.id },
            )
        return BackupJson.encode(some).replace(Regex("\"hlc\": \"[^\"]*\""), "")
    }

    private suspend fun TestPhone.topLevelIds(): Set<String> {
        val all = transactions.inTransaction { tables.snapshot(RowSelection.Live, 0) { it } }.backup
        return (
            all.routines.map { it.id } + all.workouts.map { it.id } + all.measurements.map { it.id } +
                all.photos.map { it.id }
        ).toSet()
    }

    private companion object {
        val DRIVE = SyncStore.GoogleDrive
        const val ACCOUNT = "lifter@example.com"
        const val BACKUP = "content://backup.zip"
    }
}
