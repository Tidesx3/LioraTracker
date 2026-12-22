package app.liora.core.database

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.koin.dsl.module
import java.nio.file.Path
import kotlin.io.path.absolutePathString

/**
 * One query after the other. The server reads repositories' flows inside a transaction (see `ChangeTracker`), and
 * those can run several queries at once. In a transaction they all share its connection, which Room doesn't guard
 * then: two at the same time take the whole process down.
 */
fun oneQueryAtATime(): CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

/** Liora's database in [file], for the server. Null keeps it in memory, for tests. */
fun jvmDatabaseModule(file: Path?) =
    module {
        single<RoomDatabase.Builder<LioraDatabase>> {
            if (file == null) {
                Room.inMemoryDatabaseBuilder<LioraDatabase>()
            } else {
                Room.databaseBuilder<LioraDatabase>(name = file.absolutePathString())
            }
        }
        single<SQLiteDriver> { BundledSQLiteDriver() }
        single { QueryDispatcher(oneQueryAtATime()) }
    }
