package app.liora.server.agents

import app.liora.server.LioraServer
import app.liora.server.Phone
import app.liora.server.TestClock
import app.liora.server.eventually
import app.liora.server.withServer
import kotlinx.coroutines.flow.first
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

/** What keeps an agent's changes safe: the copy before them, the log, and undoing. */
class ChangesTest {
    private val clock = TestClock()

    private suspend fun LioraServer.routineNames() =
        liora.routines.routines
            .first()
            .map { it.name }

    private suspend fun TestAgent.rename(
        from: String,
        to: String,
    ): String = assertNotNull(call("edit_routine", """{"routines": ["$from"], "name": "$to"}""").text("changeId"))

    @Test
    fun aChangeIsLoggedAndUndoneAndRedone() =
        withAgent(clock) { agent, server ->
            val change = agent.rename("Push", "Chest")
            val logged = assertNotNull(server.changes.lastOne())
            assertEquals(change to "Claude", logged.id to logged.by.name)
            assertEquals("edit_routine" to "Chest", logged.operation to logged.things.single().name)

            assertTrue("isn’t undone" in agent.refused("undo_change", """{"change": "$change", "redo": true}"""))

            // Back and forth as often as anyone likes: it stays one change.
            repeat(2) {
                clock.advance(1.minutes)
                assertEquals(change, agent.call("undo_change", """{"change": "$change"}""").text("changeId"))
                assertEquals(listOf("Push", "Pull"), server.routineNames())
                assertTrue("undone already" in agent.refused("undo_change", """{"change": "$change"}"""))
                assertEquals("Claude", agent.call("list_changes").text("changes.0.undoneBy"))

                clock.advance(1.minutes)
                agent.call("undo_change", """{"change": "$change", "redo": true}""")
                assertEquals(listOf("Chest", "Pull"), server.routineNames())
            }
            assertEquals(listOf<String?>(change), agent.call("list_changes").at("changes").each("change"))
        }

    @Test
    fun undoingBringsBackWhatWasDeletedAndTakesAwayWhatWasMade() =
        withAgent(clock) { agent, server ->
            val before =
                server.liora.history.workouts
                    .first()
            val deleted = agent.call("delete_workout", """{"workouts": ["push-7", "pull-3"]}""").text("changeId")
            assertEquals(
                before.size - 2,
                server.liora.history.workouts
                    .first()
                    .size,
            )
            agent.call("undo_change", """{"change": "$deleted"}""")
            assertEquals(
                before,
                server.liora.history.workouts
                    .first(),
            )

            val copied = agent.call("copy_routine", """{"routine": "Push", "name": "Push B"}""").text("changeId")
            agent.call("undo_change", """{"change": "$copied"}""")
            assertEquals(listOf("Push", "Pull"), server.routineNames())
        }

    @Test
    fun whatWasChangedAgainSinceIsNotTakenBackUnasked() =
        withAgent(clock) { agent, server ->
            val first = agent.rename("Push", "Chest")
            agent.rename("Chest", "Chest and triceps")
            val why = agent.refused("undo_change", """{"change": "$first"}""")
            assertTrue("Changed again since: routine “Chest”" in why, why)
            assertEquals("Chest and triceps", server.routineNames().first())
            agent.call("undo_change", """{"change": "$first", "force": true}""")
            assertEquals("Push", server.routineNames().first())
            // Making it again brings back both, so undoing it still isn't about this change alone.
            agent.call("undo_change", """{"change": "$first", "redo": true}""")
            assertEquals("Chest and triceps", server.routineNames().first())
            assertTrue("Changed again since" in agent.refused("undo_change", """{"change": "$first"}"""))
        }

    @Test
    fun makingAChangeAgainDoesntReplaceWhatCameAfterItsUndoing() =
        withAgent(clock) { agent, server ->
            val change = agent.rename("Push", "Chest")
            agent.call("undo_change", """{"change": "$change"}""")
            agent.rename("Push", "Push A")
            assertTrue("Changed again since" in agent.refused("undo_change", """{"change": "$change", "redo": true}"""))
            assertEquals("Push A", server.routineNames().first())
        }

    @Test
    fun changesInDifferentPlacesAreUndoneApart() =
        withAgent(clock) { agent, server ->
            val first = agent.rename("Push", "Chest")
            agent.rename("Pull", "Back")
            agent.call("undo_change", """{"change": "$first"}""")
            assertEquals(listOf("Push", "Back"), server.routineNames())
        }

    @Test
    fun aTrialSaysWhatWouldHappenAndLeavesEverything() =
        withAgent(clock) { agent, server ->
            val answer = agent.call("delete_routine", """{"routines": ["Push"], "trial": true}""")
            assertEquals("true" to null, answer.text("trial") to answer.text("changeId"))
            assertEquals("Push", answer.text("changed.0.name"))
            assertEquals(listOf("Push", "Pull"), server.routineNames())
            assertNull(server.changes.lastOne())
            assertEquals(0, server.copiesBeforeAgents.all().size)
        }

    @Test
    fun severalChangesAreOneOrNone() =
        withAgent(clock) { agent, server ->
            val changes = { last: String ->
                """
                {"changes": [
                  {"tool": "copy_routine", "arguments": {"routine": "Push", "name": "Push B"}},
                  {"tool": "edit_routine", "arguments": {"routines": ["Push B"], "notes": "Lighter"}},
                  {"tool": "delete_routine", "arguments": {"routines": ["$last"]}}]}
                """
            }
            val why = agent.refused("make_changes", changes("Legs"))
            assertTrue("changes[3]" in why, why)
            assertEquals(listOf("Push", "Pull"), server.routineNames())

            val made = agent.call("make_changes", changes("Pull"))
            assertEquals(setOf("Push", "Push B"), server.routineNames().toSet())
            agent.call("undo_change", """{"change": "${made.text("changeId")}"}""")
            assertEquals(listOf("Push", "Pull"), server.routineNames())
        }

    @Test
    fun aCopyIsMadeBeforeAnyChangeAndSharedForAWhile() =
        withAgent(clock) { agent, server ->
            agent.rename("Push", "A")
            clock.advance(5.minutes)
            agent.rename("A", "B")
            assertEquals(1, server.copiesBeforeAgents.all().size)
            clock.advance(10.minutes)
            agent.rename("B", "C")
            assertEquals(2, server.copiesBeforeAgents.all().size)

            // The first one is from before all of it.
            val copies =
                agent
                    .call("list_copies")
                    .at("copies")
                    .each("copy")
                    .filterNotNull()
            val oldest = copies.last { it.startsWith("before-agents/") }
            val back = agent.call("go_back_to_copy", """{"copy": "$oldest"}""")
            assertEquals("Push", server.routineNames().first())
            agent.call("undo_change", """{"change": "${back.text("changeId")}"}""")
            assertEquals("C", server.routineNames().first())
        }

    @Test
    fun withoutACopyNothingIsChanged() =
        withAgent(clock) { agent, server ->
            // Something's in the way of the folder, as good as a full disk.
            val folder = server.config.copiesBeforeAgents
            folder.parent.createDirectories()
            folder.writeText("in the way")
            assertEquals(500, agent.ask("delete_routine", """{"routines": ["Push"]}""").status.value)
            assertEquals(listOf("Push", "Pull"), server.routineNames())
            assertNull(server.changes.lastOne())
            folder.deleteIfExists()
            agent.call("delete_routine", """{"routines": ["Push"]}""")
            assertEquals(listOf("Pull"), server.routineNames())
        }

    @Test
    fun aMonthLaterWhatWasBeforeIsGoneAndAYearLaterTheLine() =
        withAgent(clock) { agent, server ->
            val change = agent.rename("Push", "Chest")
            clock.advance(29.days)
            server.changes.tidy()
            assertTrue(assertNotNull(server.changes.lastOne()).canTurn)
            assertEquals(1, server.copiesBeforeAgents.all().size)

            clock.advance(2.days)
            server.changes.tidy()
            assertFalse(assertNotNull(server.changes.lastOne()).canTurn)
            assertEquals(0, server.copiesBeforeAgents.all().size)
            assertTrue("over 30 days" in agent.refused("undo_change", """{"change": "$change"}"""))

            clock.advance(340.days)
            server.changes.tidy()
            assertNull(server.changes.lastOne())
        }

    @Test
    fun thePhoneGetsWhatAnAgentChangedAndItsUndoing() =
        withServer(clock) { server ->
            eventually {
                server.liora.exercises
                    .observeExercises("en")
                    .first()
                    .isNotEmpty()
            }
            SampleTraining.fill(server)
            server.liora.somethingNew()
            Phone("Fold", client, clock).use { phone ->
                phone.pair(server)
                val routine = assertNotNull(server.liora.routines.get("push"))
                // It may come in parts, first without its folder.
                eventually {
                    phone.syncs()
                    phone.routines.get("push") == routine
                }
                val by = Changer("claude", "Claude")
                clock.advance(1.minutes)
                val made =
                    server.changes.make(by, "edit_routine") {
                        server.liora.routines.save(routine.copy(name = "Chest"))
                    }
                eventually {
                    phone.syncs()
                    phone.routines.get("push")?.name == "Chest"
                }
                clock.advance(1.minutes)
                server.changes.undo(by, assertNotNull(made.id))
                eventually {
                    phone.syncs()
                    phone.routines.get("push") == routine
                }
            }
        }

    @Test
    fun aChangeThatFailsLeavesNothingBehind() =
        withAgent(clock) { _, server ->
            assertFailsWith<IllegalStateException> {
                server.changes.make(Changer("claude", "Claude"), "test") {
                    server.liora.routines.delete("push")
                    error("Halfway")
                }
            }
            assertEquals(listOf("Push", "Pull"), server.routineNames())
            assertNull(server.changes.lastOne())
        }
}
