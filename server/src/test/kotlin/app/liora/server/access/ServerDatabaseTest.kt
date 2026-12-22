package app.liora.server.access

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import org.junit.Rule
import java.nio.file.Files
import kotlin.io.path.Path
import kotlin.io.path.deleteIfExists
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every schema version that shipped must migrate to the current one, with everyone still let in. */
class ServerDatabaseTest {
    private val databaseFile = Files.createTempFile("liora-server", ".db").also { it.deleteIfExists() }

    @get:Rule
    val helper =
        MigrationTestHelper(
            schemaDirectoryPath = Path("schemas"),
            databasePath = databaseFile,
            driver = BundledSQLiteDriver(),
            databaseClass = ServerDatabase::class,
        )

    @AfterTest
    fun cleanUp() {
        databaseFile.deleteIfExists()
    }

    @Test
    fun v1To2KeepsPhonesConnectedAndAddsTheLogOfChanges() {
        helper.createDatabase(1).apply {
            execSQL(
                """
                INSERT INTO access (id, kind, name, token_hash, created_at, last_seen_at)
                VALUES ('phone', 'Device', 'Fold', x'0102', 1000, 2000)
                """.trimIndent(),
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(2)
        migrated.prepare("SELECT name, may_write, language FROM access").use { row ->
            assertTrue(row.step())
            assertEquals("Fold", row.getText(0))
            assertEquals(1, row.getLong(1))
            assertTrue(row.isNull(2))
        }
        migrated.prepare("SELECT COUNT(*) FROM `change`").use { row ->
            assertTrue(row.step())
            assertEquals(0, row.getLong(0))
        }
        migrated.close()
    }
}
