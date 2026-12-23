package app.liora.sync.server

import app.liora.core.data.sync.DeviceIdentity
import app.liora.core.data.sync.SyncSecrets
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.util.Locale

/** The way into the user's own server from a phone called [phoneName] in the server's list. */
fun homeServerAccess(
    secrets: SyncSecrets,
    device: DeviceIdentity,
    phoneName: () -> String,
): HomeServerAccess =
    HomeServerAccess(
        HttpClient(OkHttp),
        secrets,
        device,
        language = { Locale.getDefault().toLanguageTag() },
        deviceName = phoneName,
    )
