package app.liora.core.database

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import org.koin.dsl.module
import java.nio.file.Path
import kotlin.io.path.absolutePathString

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
    }
