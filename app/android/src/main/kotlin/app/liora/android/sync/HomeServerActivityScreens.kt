package app.liora.android.sync

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.annotation.RequiresApi
import app.liora.core.ui.HomeServerScreens
import app.liora.core.ui.ScannedCode
import com.google.android.gms.common.api.ApiException
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await

/** Makes the screens for connecting to the home server from an activity. Tests swap in ones that answer at once. */
fun interface HomeServerScreensFactory {
    fun create(activity: ComponentActivity): HomeServerScreens
}

/**
 * Google's code scanner and Android's local network permission, shown from [activity]. Create it in `onCreate`: the
 * activity registers for the permission's answer before it starts.
 */
class HomeServerActivityScreens(
    private val activity: ComponentActivity,
) : HomeServerScreens {
    private var waiting: CompletableDeferred<Boolean>? = null
    private val launcher =
        activity.registerForActivityResult(RequestPermission()) { granted -> waiting?.complete(granted) }

    /** The scanner is Google Play services' own screen, so Liora never gets the camera. */
    override suspend fun scanCode(): ScannedCode {
        val options =
            GmsBarcodeScannerOptions
                .Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .enableAutoZoom()
                .build()
        return try {
            val code = GmsBarcodeScanning.getClient(activity, options).startScan().await()
            code.rawValue?.let(ScannedCode::Found) ?: ScannedCode.Unavailable
        } catch (_: CancellationException) {
            // The scanner was closed; unless it's this screen that went away.
            currentCoroutineContext().ensureActive()
            ScannedCode.Cancelled
        } catch (_: MlKitException) {
            // Play services fetches the scanner the first time it's needed.
            ScannedCode.Unavailable
        } catch (_: ApiException) {
            // No Play services on this phone, or too old ones.
            ScannedCode.Unavailable
        }
    }

    override fun mayReachHome(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
            activity.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    override suspend fun askToReachHome(orSettings: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) return true
        // Android wants a reason shown after the first no. Wanting none before and after means it didn't even ask.
        val askedBefore = wantsReason()
        val answer = CompletableDeferred<Boolean>().also { waiting = it }
        launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        val granted = answer.await()
        val refusedForGood = !askedBefore && !wantsReason()
        if (orSettings && !granted && refusedForGood) openSettings()
        return granted
    }

    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private fun wantsReason(): Boolean =
        activity.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_LOCAL_NETWORK)

    private fun openSettings() {
        val page = Uri.fromParts("package", activity.packageName, null)
        try {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, page))
        } catch (_: ActivityNotFoundException) {
            // Nowhere to go; the screen still says what's missing.
        }
    }
}

/** What the phone is called, for the server's list: its own name, or else its model. */
internal fun phoneName(context: Context): String =
    Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }
        ?: Build.MODEL
