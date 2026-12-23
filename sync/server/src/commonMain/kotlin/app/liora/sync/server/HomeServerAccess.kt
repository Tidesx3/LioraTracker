package app.liora.sync.server

import app.liora.core.data.sync.DeviceIdentity
import app.liora.core.data.sync.HomeServerPairing
import app.liora.core.data.sync.PairingCode
import app.liora.core.data.sync.PairingResult
import app.liora.core.data.sync.SyncBackend
import app.liora.core.data.sync.SyncSecrets
import app.liora.core.data.sync.SyncSignInNeededException
import app.liora.core.data.sync.SyncStoreAccess
import app.liora.core.data.sync.SyncStoreFullException
import app.liora.core.data.sync.SyncUnreachableException
import app.liora.core.model.SyncStore
import io.ktor.client.HttpClient
import kotlinx.serialization.SerializationException

/** The way into the user's own Liora server: pairing with it, and syncing once that's done. */
class HomeServerAccess(
    private val http: HttpClient,
    private val secrets: SyncSecrets,
    private val device: DeviceIdentity,
    /** The phone's language tag, like "de-DE". */
    private val language: () -> String? = { null },
    /** What this phone is called in the server's list. */
    private val deviceName: () -> String,
) : SyncStoreAccess,
    HomeServerPairing {
    override val store = SyncStore.HomeServer

    override fun read(scanned: String): PairingCode? = HomeAddress.scanned(scanned)

    override fun isAtHome(address: String): Boolean =
        try {
            HomeAddress.parse(address).atHome
        } catch (_: HomeAddress.Invalid) {
            false
        }

    override suspend fun pair(
        address: String,
        code: String,
    ): PairingResult {
        val home =
            try {
                HomeAddress.parse(address)
            } catch (e: HomeAddress.Invalid) {
                return PairingResult.BadAddress(e.reason)
            }
        val id = device.deviceId()
        return try {
            val request = PairRequest(ServerProtocol.plainCode(code), id, deviceName(), language())
            val response = ServerRequests(http, home.url).pair(request)
            val connection = ServerConnection(home.url, response.server, id, response.token)
            secrets.put(store, ServerProtocol.json.encodeToString(connection))
            PairingResult.Paired(response.server, home.url)
        } catch (_: ServerRefusedException) {
            PairingResult.WrongCode
        } catch (_: SyncUnreachableException) {
            PairingResult.Unreachable
        }
    }

    override fun open(account: String): SyncBackend =
        ServerSyncBackend {
            val connection = connection()?.takeIf { it.server == account } ?: notPaired()
            ServerApi(http, connection)
        }

    override suspend fun forget(account: String) {
        val connection = connection() ?: return
        // The token goes first: a server that's out of reach can still forget this phone from its own page.
        secrets.forget(store)
        try {
            ServerApi(http, connection).leave()
        } catch (_: SyncSignInNeededException) {
            // It has forgotten this phone already.
        } catch (e: ServerRefusedException) {
            throw SyncUnreachableException("The server kept this phone's access", e)
        } catch (e: SyncStoreFullException) {
            throw SyncUnreachableException("The server kept this phone's access", e)
        }
    }

    private suspend fun connection(): ServerConnection? =
        try {
            secrets.get(store)?.let { ServerProtocol.json.decodeFromString<ServerConnection>(it) }
        } catch (_: SerializationException) {
            null
        }
}
