package app.liora.core.database

import androidx.room.Room
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** A throwaway database for JVM tests. */
fun inMemoryLioraDatabase(queries: CoroutineDispatcher = Dispatchers.IO): LioraDatabase =
    Room.inMemoryDatabaseBuilder<LioraDatabase>().buildDatabase(queries = queries)
