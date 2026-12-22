package app.liora.core.data

import app.liora.core.common.IdGenerator
import app.liora.core.data.sync.DeviceIdentity
import app.liora.core.database.TransactionRunner
import app.liora.core.database.inMemoryLioraDatabase
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

class DeviceIdentityTest {
    private val db = inMemoryLioraDatabase()
    private val device = DeviceIdentity(db.localMetaDao(), IdGenerator())

    @AfterTest
    fun close() = db.close()

    @Test
    fun oneIdHoweverManyAskAtOnce() =
        runBlocking {
            val ids = List(20) { async { device.deviceId() } }.awaitAll()
            assertEquals(1, ids.distinct().size)
            assertEquals(ids.first(), DeviceIdentity(db.localMetaDao(), IdGenerator()).deviceId())
        }

    @Test
    fun aTransactionGetsTheIdWhileOthersWaitForTheDatabase() =
        runBlocking {
            withTimeout(10.seconds) {
                val (waiting, inside) =
                    TransactionRunner(db).inTransaction {
                        // Asks first, and gets nowhere until the transaction is over.
                        val waiting = this@runBlocking.async(start = CoroutineStart.UNDISPATCHED) { device.deviceId() }
                        waiting to device.deviceId()
                    }
                assertEquals(inside, waiting.await())
            }
        }
}
