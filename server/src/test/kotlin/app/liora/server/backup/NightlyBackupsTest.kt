package app.liora.server.backup

import app.liora.core.data.backup.BackupRepository
import app.liora.core.model.Routine
import app.liora.server.LioraServer
import app.liora.server.Phone
import app.liora.server.ServerConfig
import app.liora.server.TestClock
import app.liora.server.access.AccessKind
import app.liora.server.access.ServerDatabase
import app.liora.server.inFolder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import java.nio.file.Path
import kotlin.io.path.absolutePathString
import kotlin.io.path.createDirectories
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** The server's nightly backups: when they're made, what's in them, and which are kept. */
class NightlyBackupsTest {
    // Seven in the evening in Berlin.
    private val clock = TestClock(Instant.parse("2026-12-22T18:00:00Z"))

    @Test
    fun aBackupRestoresOnAPhone() =
        withBackups { server, backups, folder ->
            server.liora.routines.save(Routine(id = "push", name = "Push"))
            server.store.images.put("photo-1", ByteArray(3))
            val made = assertNotNull(backups.make())
            assertEquals("liora-2026-12-22-1900.zip", made.name)
            assertFalse(backups.failed)

            Phone("New phone", http = null, clock = clock).use { phone ->
                phone.backups.restore(phone.backups.read(folder.resolve(made.name).absolutePathString()))
                assertEquals("Push", phone.routines.get("push")?.name)
            }
        }

    @Test
    fun whoIsLetInIsBackedUpBesideIt() =
        withBackups { server, backups, folder ->
            server.liora.routines.save(Routine(id = "push", name = "Push"))
            server.access.letIn(AccessKind.Device, "phone", "Fold")
            backups.make()
            val copy = ServerDatabase.open(folder.resolve("server-2026-12-22-1900.db"))
            assertEquals("Fold", copy.accessDao().get("phone", AccessKind.Device)?.name)
            copy.close()
        }

    @Test
    fun oneANightAndOnlyWhenSomethingChanged() =
        withBackups { server, backups, _ ->
            // Nothing to keep yet.
            backups.makeIfDue()
            assertTrue(backups.all().isEmpty())

            server.liora.routines.save(Routine(id = "push", name = "Push"))
            // It's looked tonight already; the next is at three.
            clock.advance(7.hours)
            backups.makeIfDue()
            assertTrue(backups.all().isEmpty())
            clock.advance(1.hours + 1.hours / 60)
            backups.makeIfDue()
            assertEquals(listOf("liora-2026-12-23-0301.zip"), backups.all().map { it.name })
            backups.makeIfDue()
            assertEquals(1, backups.all().size)

            // A quiet day makes none, and one with a change does.
            clock.advance(1.days)
            backups.makeIfDue()
            assertEquals(1, backups.all().size)
            server.liora.routines.save(Routine(id = "pull", name = "Pull"))
            clock.advance(1.days)
            backups.makeIfDue()
            assertEquals(2, backups.all().size)
        }

    @Test
    fun aNightTheServerWasOffIsMadeUpFor() =
        withBackups { server, backups, _ ->
            server.liora.routines.save(Routine(id = "push", name = "Push"))
            clock.advance(9.hours)
            backups.makeIfDue()
            server.liora.routines.save(Routine(id = "pull", name = "Pull"))
            // Back on two days later, in the afternoon.
            clock.advance(2.days + 10.hours)
            backups.makeIfDue()
            assertEquals(2, backups.all().size)
        }

    @Test
    fun oldOnesAreThinnedOutInPairs() =
        withBackups { server, backups, folder ->
            repeat(60) { day ->
                server.liora.routines.save(Routine(id = "push", name = "Day $day"))
                clock.advance(1.days)
                backups.makeIfDue()
            }
            val names = folder.listDirectoryEntries().map { it.name }
            val zips = names.filter { it.endsWith(".zip") }
            // Seven days, the weeks and months before them; far from sixty.
            assertTrue(zips.size in 10..12, zips.toString())
            assertEquals(
                zips.map { it.removePrefix("liora-").removeSuffix(".zip") }.toSet(),
                names.filter { it.endsWith(".db") }.map { it.removePrefix("server-").removeSuffix(".db") }.toSet(),
            )
        }

    @Test
    fun otherFilesInTheFolderAreLeftAlone() =
        withBackups { server, backups, folder ->
            folder.createDirectories().resolve("notes.txt").writeText("mine")
            folder.resolve("liora-old.zip").writeText("mine too")
            server.liora.routines.save(Routine(id = "push", name = "Push"))
            backups.make()
            assertEquals(1, backups.all().size)
            assertTrue(folder.listDirectoryEntries().map { it.name }.containsAll(listOf("notes.txt", "liora-old.zip")))
            assertNull(backups.find("notes.txt"))
            assertNull(backups.find("../server.db"))
        }

    @Test
    fun aBackupThatCantBeWrittenIsSaidToHaveFailed() =
        inFolder { folder ->
            LioraServer(ServerConfig(folder), clock).use { server ->
                runBlocking {
                    server.liora.routines.save(Routine(id = "push", name = "Push"))
                    // A file where the folder should be.
                    folder.resolve("backups").writeText("in the way")
                    assertNull(server.backups.make())
                    assertTrue(server.backups.failed)
                    assertNotNull(server.liora.routines.get("push"))
                    assertEquals(
                        1,
                        server.liora.routines.routines
                            .first()
                            .size,
                    )
                }
            }
        }

    private fun withBackups(test: suspend (LioraServer, NightlyBackups, Path) -> Unit) =
        inFolder { root ->
            LioraServer(ServerConfig(root), clock).use { server ->
                val folder = root.resolve("backups")
                val settings = ServerDatabase.open(file = null)
                val liora: BackupRepository = server.liora.backups
                val backups =
                    NightlyBackups(
                        folder,
                        liora,
                        settings.settingDao(),
                        copyServer = { ServerDatabase.copy(root.resolve("server.db"), it) },
                        clock = clock,
                    ) { TimeZone.of("Europe/Berlin") }
                runBlocking { test(server, backups, folder) }
                settings.close()
            }
        }
}
