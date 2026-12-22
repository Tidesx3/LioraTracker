package app.liora.core.model

/**
 * The places a device can keep its data in step with, each on its own: one that can't be reached doesn't
 * hold up the other, and what comes in from one goes on to the other.
 */
enum class SyncStore {
    /** The user's own Liora server. */
    HomeServer,

    /** Liora's hidden folder in the user's Google Drive. */
    GoogleDrive,
}
