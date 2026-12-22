package app.liora.server.http

import app.liora.core.data.sync.PairingResult
import app.liora.core.data.sync.SyncOutcome
import app.liora.core.data.sync.SyncProblem
import app.liora.core.model.Routine
import app.liora.core.model.SyncStore
import app.liora.server.ADDRESS
import app.liora.server.LioraServer
import app.liora.server.Phone
import app.liora.server.ServerConfig
import app.liora.server.TestClock
import app.liora.server.access.AccessKind
import app.liora.server.eventually
import app.liora.server.inFolder
import app.liora.server.withServer
import app.liora.sync.server.ServerProtocol
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours

/** Phones syncing with the server as the app does, over HTTP, and the server keeping up itself. */
class SyncOverHttpTest {
    private val clock = TestClock()

    private inline fun phones(
        vararg names: String,
        client: HttpClient?,
        test: (List<Phone>) -> Unit,
    ) {
        val phones = names.map { Phone(it, client, clock) }
        try {
            test(phones)
        } finally {
            phones.forEach { it.close() }
        }
    }

    @Test
    fun whatOnePhoneKnowsReachesTheOtherAndTheServer() =
        withServer(clock) { server ->
            phones("Fold", "Tablet", client = client) { (fold, tablet) ->
                fold.train("Push")
                fold.save(Routine(id = "push", name = "Push"))
                fold.weighIn(LocalDate(2026, 12, 21), 82.5)
                val photo = assertNotNull(fold.photograph("front.jpg"))
                fold.pair(server)
                fold.syncs()
                tablet.pair(server)
                tablet.syncs()

                assertEquals(setOf<String?>("Push"), tablet.workoutNames())
                assertEquals("Push", tablet.routines.get("push")?.name)
                assertEquals(
                    1,
                    tablet.body.measurements
                        .first()
                        .size,
                )
                assertContentEquals("front.jpg".encodeToByteArray(), tablet.images[photo.id])
                eventually {
                    server.liora.history.workouts
                        .first()
                        .size == 1
                }
                assertEquals(
                    "Push",
                    server.liora.routines
                        .get("push")
                        ?.name,
                )

                // And back, deletions included.
                clock.advance(1.hours)
                tablet.train("Pull")
                tablet.history.delete(
                    tablet.history.workouts
                        .first()
                        .single { it.name == "Push" }
                        .id,
                )
                tablet.syncs()
                fold.syncs()
                assertEquals(setOf<String?>("Pull"), fold.workoutNames())
                eventually {
                    server.liora.history.workouts
                        .first()
                        .map { it.name } == listOf("Pull")
                }
                assertEquals(0, fold.state().pending)
                assertTrue(assertNotNull(fold.state().usedBytes) > 0)
            }
        }

    @Test
    fun aChangeOnTheServerReachesThePhones() =
        withServer(clock) { server ->
            phones("Fold", client = client) { (fold) ->
                fold.save(Routine(id = "push", name = "Push"))
                fold.pair(server)
                fold.syncs()
                eventually { server.liora.routines.get("push") != null }

                clock.advance(1.hours)
                server.liora.routines.save(assertNotNull(server.liora.routines.get("push")).copy(name = "Push day"))
                server.liora.sync.syncNow()
                eventually {
                    fold.syncs()
                    fold.routines.get("push")?.name == "Push day"
                }
            }
        }

    @Test
    fun piledUpBatchesBecomeOne() =
        withServer(clock, snapshotAfter = 3) { server ->
            phones("Fold", "Tablet", client = client) { (fold, tablet) ->
                fold.pair(server)
                repeat(5) {
                    clock.advance(1.hours)
                    fold.train("Workout $it")
                    fold.syncs()
                }
                tablet.pair(server)
                tablet.syncs()
                assertEquals(5, tablet.workoutNames().size)
                // Its snapshot and what came after, not all five.
                assertTrue(
                    server.store
                        .newFor("someone-new", 0)
                        .numbers.size < 5,
                )
                eventually {
                    server.liora.history.workouts
                        .first()
                        .size == 5
                }
            }
        }

    @Test
    fun aDisconnectedPhoneIsToldToSignInAgainAndCarriesOnOnceItHas() =
        withServer(clock) { server ->
            phones("Fold", client = client) { (fold) ->
                fold.pair(server)
                fold.syncs()
                val device =
                    server.access.devices
                        .first()
                        .single()
                assertEquals("Fold", device.name)
                server.access.remove(AccessKind.Device, device.id)

                fold.train("Push")
                assertEquals(SyncOutcome.Stopped, fold.sync())
                assertEquals(SyncProblem.SignInNeeded, fold.state().problem)

                fold.pair(server)
                assertNull(fold.state().problem)
                // The same server, so it goes on where it stopped: only the workout is waiting.
                assertEquals(1, fold.state().pending)
                fold.syncs()
                eventually {
                    server.liora.history.workouts
                        .first()
                        .size == 1
                }
            }
        }

    @Test
    fun disconnectingOnThePhoneTakesItOffTheServersList() =
        withServer(clock) { server ->
            phones("Fold", client = client) { (fold) ->
                fold.pair(server)
                fold.syncs()
                fold.sync.disconnect(SyncStore.HomeServer)
                assertTrue(
                    server.access.devices
                        .first()
                        .isEmpty(),
                )
                assertNull(fold.state().account)
            }
        }

    @Test
    fun aNewServerAtTheSameAddressDoesntGetTheTrainingUnasked() {
        // The one the phone paired with is gone; another answers, a friend's or one started from nothing.
        phones("Fold", client = null) { (fold) ->
            withServer(clock) { old ->
                fold.http = client
                fold.train("Push")
                fold.pair(old)
                fold.syncs()
            }
            withServer(clock) { other ->
                fold.http = client
                // It doesn't know the phone, and says so.
                assertEquals(SyncOutcome.Stopped, fold.sync())
                assertTrue(
                    other.store
                        .newFor("anyone", 0)
                        .numbers
                        .isEmpty(),
                )

                // Paired with, it's another store: it gets everything, not only what's new.
                fold.pair(other)
                fold.syncs()
                eventually {
                    other.liora.history.workouts
                        .first()
                        .size == 1
                }
            }
        }
    }

    @Test
    fun aServerThatOnlyPretendsNeverSeesTheToken() =
        withServer(clock) { server ->
            phones("Fold", client = client) { (fold) ->
                fold.train("Push")
                fold.pair(server)
                val device =
                    server.access.devices
                        .first()
                        .single()
                // It knows the phone's id, but a token of its own making.
                server.access.letIn(AccessKind.Device, device.id, "Fold")
                assertEquals(SyncOutcome.TryLater, fold.sync())
                assertEquals(SyncProblem.Unreachable, fold.state().problem)
                assertTrue(
                    server.store
                        .newFor("anyone", 0)
                        .numbers
                        .isEmpty(),
                )
            }
        }

    @Test
    fun codesWorkOnceAndOnlyWhileShown() =
        withServer(clock) { server ->
            phones("Fold", "Tablet", client = client) { (fold, tablet) ->
                // Nobody has opened the page.
                assertEquals(PairingResult.WrongCode, fold.access.pair(ADDRESS, "ABCD-EFGH"))
                val code = server.pairingCode.show().text
                // Typed in small letters, without the dash.
                val typed = code.lowercase().replace("-", "")
                assertTrue(fold.access.pair(ADDRESS, typed) is PairingResult.Paired)
                assertEquals(PairingResult.WrongCode, tablet.access.pair(ADDRESS, code))

                val next = server.pairingCode.show().text
                clock.advance(1.hours)
                assertEquals(PairingResult.WrongCode, tablet.access.pair(ADDRESS, next))
            }
        }

    @Test
    fun guessingCodesEndsThem() =
        withServer(clock) { server ->
            phones("Fold", client = client) { (fold) ->
                val code = server.pairingCode.show().text
                repeat(5) { assertEquals(PairingResult.WrongCode, fold.access.pair(ADDRESS, "2222-2222")) }
                assertEquals(PairingResult.WrongCode, fold.access.pair(ADDRESS, code))
                // And whoever keeps at it isn't listened to for a while, with the right one either.
                repeat(5) { fold.access.pair(ADDRESS, "2222-2222") }
                assertEquals(PairingResult.WrongCode, fold.access.pair(ADDRESS, server.pairingCode.show().text))
            }
        }

    @Test
    fun nothingIsAnsweredWithoutAToken() =
        withServer(clock) { server ->
            val paths =
                listOf(
                    ServerProtocol.STATUS,
                    ServerProtocol.BATCHES,
                    "${ServerProtocol.BATCHES}/1",
                    "${ServerProtocol.IMAGES}/x",
                )
            for (path in paths) {
                assertEquals(HttpStatusCode.Unauthorized, client.get(path).status, path)
                assertEquals(HttpStatusCode.Unauthorized, client.get(path) { bearerAuth("made-up") }.status, path)
            }
            // A browser's session isn't a phone's.
            val browser = server.access.letIn(AccessKind.Browser, "browser", "Firefox")
            assertEquals(HttpStatusCode.Unauthorized, client.get(ServerProtocol.STATUS) { bearerAuth(browser) }.status)
        }

    @Test
    fun brokenUploadsAreTurnedDown() =
        withServer(clock) { server ->
            val token = server.access.letIn(AccessKind.Device, "phone", "Phone")
            val answer =
                client.post(ServerProtocol.BATCHES) {
                    bearerAuth(token)
                    setBody("not gzip".encodeToByteArray())
                }
            assertEquals(HttpStatusCode.BadRequest, answer.status)
            assertTrue("Invalid" in answer.bodyAsText())
            val outside =
                client.put("${ServerProtocol.IMAGES}/..%2F..%2Fserver.db") {
                    bearerAuth(token)
                    setBody(ByteArray(3))
                }
            assertEquals(HttpStatusCode.BadRequest, outside.status)
            val huge =
                client.post(ServerProtocol.BATCHES) {
                    bearerAuth(token)
                    header(HttpHeaders.ContentLength, "900000000")
                    setBody(ByteArray(1))
                }
            assertTrue(huge.status.value >= 400)
            assertTrue(
                server.store
                    .newFor("anyone", 0)
                    .numbers
                    .isEmpty(),
            )
        }

    @Test
    fun everythingIsStillThereAfterARestart() =
        inFolder { folder ->
            phones("Fold", client = null) { (fold) ->
                LioraServer(ServerConfig(folder), clock).use { server ->
                    testApplication {
                        application { liora(server) }
                        server.start()
                        fold.http = client
                        fold.train("Push")
                        fold.pair(server)
                        fold.syncs()
                        eventually {
                            server.liora.history.workouts
                                .first()
                                .size == 1
                        }
                    }
                }
                clock.advance(1.hours)
                LioraServer(ServerConfig(folder), clock).use { server ->
                    testApplication {
                        application { liora(server) }
                        server.start()
                        fold.http = client
                        fold.train("Pull")
                        fold.syncs()
                        eventually {
                            server.liora.history.workouts
                                .first()
                                .size == 2
                        }
                    }
                }
            }
        }
}
