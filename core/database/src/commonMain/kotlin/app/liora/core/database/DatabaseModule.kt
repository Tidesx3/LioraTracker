package app.liora.core.database

import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteDriver
import kotlinx.coroutines.Dispatchers
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * DAOs and transactions. The platform supplies a `RoomDatabase.Builder<LioraDatabase>` and an
 * [SQLiteDriver], e.g. [androidDatabaseModule] on Android.
 */
fun databaseModule(): Module =
    module {
        single {
            get<RoomDatabase.Builder<LioraDatabase>>()
                .buildDatabase(get<SQLiteDriver>(), getOrNull<QueryDispatcher>()?.dispatcher ?: Dispatchers.IO)
        }
        single { TransactionRunner(get()) }
        single { get<LioraDatabase>().exerciseDao() }
        single { get<LioraDatabase>().workoutDao() }
        single { get<LioraDatabase>().routineDao() }
        single { get<LioraDatabase>().localMetaDao() }
        single { get<LioraDatabase>().measurementDao() }
        single { get<LioraDatabase>().progressPhotoDao() }
        single { get<LioraDatabase>().preferenceDao() }
        single { get<LioraDatabase>().gymProfileDao() }
        single { get<LioraDatabase>().backupDao() }
        single { get<LioraDatabase>().syncDao() }
    }
