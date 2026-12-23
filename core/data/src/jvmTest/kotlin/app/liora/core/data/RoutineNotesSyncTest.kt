package app.liora.core.data

import app.liora.core.data.sync.PulledBatches
import app.liora.core.data.sync.SyncBackend
import app.liora.core.data.sync.key
import app.liora.core.model.Routine
import app.liora.core.model.RoutineExercise
import app.liora.core.model.RoutineSet
import app.liora.core.model.SyncStore
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes

/**
 * A routine's notes on its exercises between devices that update at different times. Liora up to 0.5.0 doesn't know
 * them: it leaves them out of what it writes and skips them in what it reads.
 */
class RoutineNotesSyncTest {
    private val store = InMemoryStore()
    private val clock = TestClock()
    private val phone = TestPhone("phone", clock)
    private val server = TestPhone("server", clock)
    private var serverIsOld = true

    @AfterTest
    fun tearDown() = listOf(phone, server).forEach { it.database.close() }

    @Test
    fun anOlderVersionsEditsTakeNoNotesAway() =
        runTest {
            phone.routines.save(routine("push", note = "Elbows in"))
            phone.routines.save(routine("upper", note = null))
            phone.sync()
            server.sync()

            clock.advance(5.minutes)
            server.edit("push") { copy(restSeconds = 30) }
            server.edit("upper") { copy(restSeconds = 30) }
            server.sync()
            phone.sync()
            assertEquals(30 to "Elbows in", phone.shown("push"))
            assertEquals(30 to null, phone.shown("upper"))

            // The update reads again what it couldn't before, so the server has the notes at once.
            server.update()
            server.sync()
            assertEquals(30 to "Elbows in", server.shown("push"))
            phone.assertSameAs(server)

            // And from there on it's like any other change, both ways.
            clock.advance(5.minutes)
            server.edit("push") { copy(note = "Elbows in, slow") }
            server.edit("upper") { copy(note = "Light") }
            server.sync()
            clock.advance(5.minutes)
            phone.routines.setExerciseNote("push-squat", null)
            phone.sync()
            server.sync()
            assertEquals(30 to null, phone.shown("push"))
            assertEquals(30 to "Light", phone.shown("upper"))
            phone.assertSameAs(server)
        }

    @Test
    fun whatAnUpdateMadeOfTheSharedNoteGivesWayToWhatThePhoneSays() =
        runTest {
            phone.routines.save(routine("push", note = "Seat on 4"))
            phone.routines.save(routine("upper", note = null))
            phone.sync()
            server.sync()

            // Updating gave each routine the note the exercise had, also where the phone had removed it already.
            server.update(sharedNote = "Seat on 4")
            assertEquals(null to "Seat on 4", server.shown("upper"))
            server.sync()
            assertEquals(null to null, server.shown("upper"))
            assertEquals(null to "Seat on 4", server.shown("push"))
            phone.sync()
            phone.assertSameAs(server)
        }

    @Test
    fun aRoutineFromAnOlderVersionShowsTheExercisesOwnNote() =
        runTest {
            server.exercises.setNote(TestPhone.SQUAT, "Seat on 4")
            server.routines.save(routine("push", note = null))
            server.sync()
            phone.sync()
            assertEquals(null to "Seat on 4", phone.shown("push"))
        }

    @Test
    fun nothingIsReadAgainOnceTheNotesAreKnown() =
        runTest {
            serverIsOld = false
            phone.routines.save(routine("push", note = "Elbows in"))
            phone.sync()
            server.sync()
            server.sync()
            assertEquals(listOf(null, null, "1"), asked)
        }

    /** The cursors asked for, in order. */
    private val asked = mutableListOf<String?>()

    private suspend fun TestPhone.sync() {
        val old = this === server && serverIsOld
        sync.sync(
            SyncStore.HomeServer,
            object : SyncBackend by store {
                override suspend fun pull(
                    deviceId: String,
                    cursor: String?,
                ): PulledBatches {
                    asked += cursor
                    val pulled = store.pull(deviceId, cursor)
                    return if (old) PulledBatches(pulled.batches.map(::withoutNotes), pulled.cursor) else pulled
                }

                override suspend fun push(
                    deviceId: String,
                    batch: ByteArray,
                ) = store.push(deviceId, if (old) withoutNotes(batch) else batch)
            },
        )
    }

    /** The device as it starts after updating: it never read notes, and gave each routine the [sharedNote]. */
    private suspend fun TestPhone.update(sharedNote: String? = null) {
        serverIsOld = false
        meta.delete(SyncStore.HomeServer.key("reads"))
        if (sharedNote == null) return
        val rows = listOf("push", "upper").flatMap { database.routineDao().exercisesOf(it) }
        database.routineDao().upsertExercises(rows.map { it.copy(note = sharedNote) })
    }

    private suspend fun TestPhone.edit(
        routineId: String,
        change: RoutineExercise.() -> RoutineExercise,
    ) {
        val routine = routines.get(routineId)!!
        routines.save(routine.copy(exercises = routine.exercises.map(change)))
    }

    /** The rest and the note on the routine's one exercise. */
    private suspend fun TestPhone.shown(routineId: String): Pair<Int?, String?> =
        routines
            .get(routineId)!!
            .exercises
            .single()
            .let { it.restSeconds to it.note }

    private fun routine(
        id: String,
        note: String?,
    ) = Routine(
        id = id,
        name = id,
        exercises =
            listOf(
                RoutineExercise(
                    id = "$id-squat",
                    exerciseId = TestPhone.SQUAT,
                    note = note,
                    sets = listOf(RoutineSet("$id-1")),
                ),
            ),
    )

    private fun withoutNotes(batch: ByteArray): ByteArray =
        batch.decodeToString().replace(Regex(""","note":"[^"]*""""), "").encodeToByteArray()
}
