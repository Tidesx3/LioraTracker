package app.liora.core.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** How scanning a code went. */
sealed interface ScannedCode {
    /** What the code says, whatever it is. */
    data class Found(
        val text: String,
    ) : ScannedCode

    /** The user closed the scanner. */
    data object Cancelled : ScannedCode

    /** The scanner can't open, e.g. while Google Play services still fetches it. */
    data object Unavailable : ScannedCode
}

/** The phone's own screens for connecting to the user's server at home. */
interface HomeServerScreens {
    /** Scans a QR code with the camera. */
    suspend fun scanCode(): ScannedCode

    /** Whether Android lets Liora reach devices in the home network, which it asks the user about since 17. */
    fun mayReachHome(): Boolean

    /**
     * Android's question whether Liora may reach them; true when it may afterwards. Once the user has said no for
     * good Android doesn't ask any more: with [orSettings], Liora's page in Android's settings opens instead.
     */
    suspend fun askToReachHome(orSettings: Boolean = false): Boolean
}

/** The app provides it (`MainActivity`), since these screens need the activity. */
val LocalHomeServerScreens =
    staticCompositionLocalOf<HomeServerScreens> {
        object : HomeServerScreens {
            override suspend fun scanCode() = ScannedCode.Unavailable

            override fun mayReachHome() = true

            override suspend fun askToReachHome(orSettings: Boolean) = true
        }
    }
