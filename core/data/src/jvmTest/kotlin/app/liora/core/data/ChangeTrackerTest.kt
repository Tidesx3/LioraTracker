package app.liora.core.data

import app.liora.core.data.backup.ChangeKind
import app.liora.core.data.backup.ChangedThing
import app.liora.core.data.backup.CopyPart
import app.liora.core.data.backup.TrackedChange
import app.liora.core.database.inMemoryLioraDatabase
import app.liora.core.database.oneQueryAtATime
import app.liora.core.model.ExerciseDraft
import app.liora.core.model.Mass
import app.liora.core.model.MeasurementType
import app.liora.core.model.RepRange
import app.liora.core.model.Routine
import app.liora.core.model.RoutineExercise
import app.liora.core.model.RoutineSet
import app.liora.core.model.TrackingType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes

/** Several repositories' writes in one go, all of them or none, and each such change undone on its own. */
class ChangeTrackerTest {
    private val phone = TestPhone("server", database = inMemoryLioraDatabase(oneQueryAtATime()))
    private val kept = mutableListOf<TrackedChange>()

    private val push =
        Routine(
            id = "push",
            name = "Push",
            exercises =
                listOf(
                    RoutineExercise(
                        "bench",
                        exerciseId = "press",
                        sets = listOf(RoutineSet("one", reps = RepRange(8))),
                    ),
                ),
        )

    private suspend fun change(change: suspend () -> Unit): TrackedChange {
        phone.clock.advance(1.minutes)
        phone.changes.track(keep = { _, done -> kept += done }, change = change)
        return kept.last()
    }

    private suspend fun undo(change: TrackedChange) = change { phone.changes.putBack(change.before) }

    private fun List<ChangedThing>.briefly() = map { Triple(it.part, it.name, it.kind) }

    @Test
    fun stepsSeeWhatTheOnesBeforeThemWrote() =
        runBlocking {
            val done =
                change {
                    val folder = phone.routines.createFolder("Push Pull Legs")
                    phone.routines.setRotation(folder, rotation = true)
                    check(
                        phone.routines.folders
                            .first()
                            .single()
                            .rotation,
                    )
                    phone.routines.save(push.copy(folderId = folder))
                    phone.routines.duplicate("push", "Push B")
                }

            assertEquals(
                listOf(
                    Triple(CopyPart.Folders, "Push Pull Legs", ChangeKind.Added),
                    Triple(CopyPart.Routines, "Push", ChangeKind.Added),
                    Triple(CopyPart.Routines, "Push B", ChangeKind.Added),
                ),
                done.things.briefly(),
            )
        }

    @Test
    fun nothingStaysWhenAStepFailsOrTheChangeCantBeKept() =
        runBlocking {
            assertFailsWith<IllegalStateException> {
                change {
                    phone.routines.createFolder("Half done")
                    error("The second step can't be done")
                }
            }
            assertFailsWith<IllegalStateException> {
                phone.changes.track(keep = { _, _ -> error("The log is full") }) { phone.routines.save(push) }
            }

            assertEquals(emptyList(), phone.routines.folders.first())
            assertEquals(emptyList(), phone.routines.routines.first())
        }

    @Test
    fun undoingPutsBackOnlyWhatTheChangeTouched() =
        runBlocking {
            phone.routines.save(push)
            val swap =
                change {
                    phone.routines.save(push.copy(name = "Push A", exercises = emptyList()))
                    phone.exercises.setNote("press", "Elbows in")
                }
            phone.body.saveDay(DAY, mapOf(MeasurementType.Bodyweight to 80.0), TimeZone.UTC)

            assertEquals(emptyList(), phone.changes.changedSince(swap.things))
            val undone = undo(swap)

            assertEquals(push, phone.routines.get("push"))
            assertNull(
                phone.database
                    .exerciseDao()
                    .getSettings("press")
                    ?.takeIf { it.sync.deletedAt == null }
                    ?.stickyNote,
            )
            assertEquals(
                1,
                phone.body.measurements
                    .first()
                    .size,
            )

            // An undo is a change like any other.
            undo(undone)
            assertEquals("Push A", phone.routines.get("push")?.name)
        }

    @Test
    fun whatAChangeMadeGoesAgainAndWhatItDeletedComesBack() =
        runBlocking {
            phone.routines.save(push)
            val made = change { phone.exercises.createCustom(ExerciseDraft("Y-Raise", TrackingType.WeightReps)) }
            val deleted = change { phone.routines.delete("push") }

            assertEquals(listOf(Triple(CopyPart.Exercises, "Y-Raise", ChangeKind.Added)), made.things.briefly())
            assertEquals(listOf(Triple(CopyPart.Routines, "Push", ChangeKind.Deleted)), deleted.things.briefly())
            undo(made)
            undo(deleted)

            assertEquals(
                0,
                phone.exercises
                    .observeExercises("en")
                    .first()
                    .count { it.name == "Y-Raise" },
            )
            assertEquals(push, phone.routines.get("push"))
        }

    @Test
    fun aThingChangedSinceIsNamed() =
        runBlocking {
            phone.routines.save(push)
            val renamed = change { phone.routines.save(push.copy(name = "Push A")) }
            val set = RoutineSet("one", reps = RepRange(8), weight = Mass(60.0))
            phone.clock.advance(1.minutes)
            phone.routines.save(
                push.copy(name = "Push A", exercises = push.exercises.map { it.copy(sets = listOf(set)) }),
            )

            assertEquals(listOf("Push A"), phone.changes.changedSince(renamed.things).map { it.name })
        }

    @Test
    fun aDeletedPhotoComesBackWithItsImage() =
        runBlocking {
            val photo = checkNotNull(phone.photos.add("front.jpg", null))
            val deleted = change { phone.photos.delete(photo.id) }
            assertEquals(emptyList(), phone.photos.photos.first())

            undo(deleted)

            assertEquals(listOf(photo), phone.photos.photos.first())
        }

    private companion object {
        val DAY = LocalDate(2026, 9, 28)
    }
}
