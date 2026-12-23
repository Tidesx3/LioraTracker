package app.liora.server.http

import java.util.Locale

/** What went wrong with a form. */
internal enum class Problem {
    WrongCode,
    WrongPassword,
    PasswordTooShort,
    PasswordTooLong,
    PasswordsDiffer,
    TooManyTries,
}

/** The pages' words, in each language. */
@Suppress("LongParameterList") // one per text
internal class Texts(
    val locale: Locale,
    val setupTitle: String,
    val setupBody: String,
    val setupCode: String,
    val setupPassword: String,
    val setupPasswordHint: String,
    val setupRepeat: String,
    val setupButton: String,
    val signInTitle: String,
    val signInPassword: String,
    val signInButton: String,
    val signInForgot: String,
    val signOut: String,
    val toTraining: String,
    val connectTitle: String,
    val connectSteps: List<String>,
    val connectTyping: String,
    val connectAddress: String,
    val connectCode: String,
    val connectQr: String,
    val connectLocal: String,
    val devicesTitle: String,
    val devicesNone: String,
    val deviceSeen: (String) -> String,
    val deviceDisconnect: String,
    val deviceDisconnectBody: String,
    val backupsTitle: String,
    val backupsBody: String,
    val backupsNone: String,
    val backupsNow: String,
    val backupsAll: (Int) -> String,
    val backupsDownload: String,
    val backupsFailed: String,
    val hereTitle: String,
    val hereWorkouts: String,
    val hereRoutines: String,
    val hereLast: String,
    val hereNone: String,
    val newerPhone: String,
    val scannedTitle: String,
    val scannedBody: String,
    val problems: Map<Problem, String>,
    val agents: AgentTexts,
) {
    companion object {
        /** The first language of the browser's that Liora speaks. */
        fun of(acceptLanguage: String?): Texts {
            val wanted =
                try {
                    Locale.LanguageRange.parse(acceptLanguage.orEmpty().ifBlank { "en" })
                } catch (_: IllegalArgumentException) {
                    emptyList()
                }
            val language = Locale.lookup(wanted, listOf(Locale.ENGLISH, Locale.GERMAN))
            return if (language == Locale.GERMAN) german(regional(wanted, "de")) else english(regional(wanted, "en"))
        }

        /** Dates as people write them where the browser is from, such as "en-GB". */
        private fun regional(
            wanted: List<Locale.LanguageRange>,
            language: String,
        ): Locale = Locale.forLanguageTag(wanted.firstOrNull { it.range.startsWith("$language-") }?.range ?: language)

        @Suppress("LongMethod") // one entry per text
        private fun english(locale: Locale) =
            Texts(
                locale = locale,
                setupTitle = "Welcome home",
                setupBody =
                    "This is your own Liora server. Choose a password for this page. The setup code is in the " +
                        "server’s log, so only you can do this.",
                setupCode = "Setup code",
                setupPassword = "New password",
                setupPasswordHint = "At least 10 characters",
                setupRepeat = "Once more",
                setupButton = "Set password",
                signInTitle = "Good to see you",
                signInPassword = "Password",
                signInButton = "Sign in",
                signInForgot = "Forgot it? Run “reset-password” on the server; the guide says how.",
                signOut = "Sign out",
                toTraining = "Your training",
                connectTitle = "Connect a phone",
                connectSteps =
                    listOf(
                        "Open Liora on the phone.",
                        "Go to Settings › Sync › Your server.",
                        "Tap “Scan the code” and point it here.",
                    ),
                connectTyping = "Or type this instead",
                connectAddress = "Address",
                connectCode = "Code",
                connectQr = "QR code for connecting a phone",
                connectLocal =
                    "A phone can’t reach the server as “localhost”. Open this page at the server’s address in your " +
                        "network first, and the code will have that.",
                devicesTitle = "Your phones",
                devicesNone = "None yet. The first one brings all its training along.",
                deviceSeen = { "Last here $it" },
                deviceDisconnect = "Disconnect",
                deviceDisconnectBody =
                    "It stops syncing with this server. Everything stays here and on the phone, and you can connect " +
                        "it again.",
                backupsTitle = "Backups",
                backupsBody =
                    "Every night at 3 when something changed. The last 7 days, 4 weeks and 12 months are kept, and " +
                        "each one restores on a phone, under Settings › Your data.",
                backupsNone = "The first one is made tonight.",
                backupsNow = "Back up now",
                backupsAll = { "All $it backups" },
                backupsDownload = "Download",
                backupsFailed =
                    "The last backup failed. The server’s log says why; it’s often a full disk. The server keeps " +
                        "trying.",
                hereTitle = "What’s here",
                hereWorkouts = "Workouts",
                hereRoutines = "Routines",
                hereLast = "Last workout",
                hereNone = "Nothing yet",
                newerPhone =
                    "A phone runs a newer Liora than this server. Your phones still sync with each other, but the " +
                        "server can’t read what’s new until you update it.",
                scannedTitle = "Nearly there",
                scannedBody =
                    "This code is for Liora, not the camera. Open Liora on your phone, go to Settings › Sync › Your " +
                        "server, and scan it from there.",
                problems =
                    mapOf(
                        Problem.WrongCode to
                            "That’s not the setup code. Look for the newest one in the server’s log.",
                        Problem.WrongPassword to "That’s not the password.",
                        Problem.PasswordTooShort to "Make it at least 10 characters long.",
                        Problem.PasswordTooLong to "That’s too long. 200 characters is the limit.",
                        Problem.PasswordsDiffer to "The two passwords aren’t the same.",
                        Problem.TooManyTries to "Too many wrong tries. Wait ten minutes and try again.",
                    ),
                agents = AgentTexts.English,
            )

        @Suppress("LongMethod") // one entry per text
        private fun german(locale: Locale) =
            Texts(
                locale = locale,
                setupTitle = "Willkommen zu Hause",
                setupBody =
                    "Das ist dein eigener Liora-Server. Such dir ein Passwort für diese Seite aus. Der " +
                        "Einrichtungscode steht im Protokoll des Servers, damit nur du das kannst.",
                setupCode = "Einrichtungscode",
                setupPassword = "Neues Passwort",
                setupPasswordHint = "Mindestens 10 Zeichen",
                setupRepeat = "Noch einmal",
                setupButton = "Passwort festlegen",
                signInTitle = "Schön, dass du da bist",
                signInPassword = "Passwort",
                signInButton = "Anmelden",
                signInForgot =
                    "Vergessen? Führ auf dem Server „reset-password“ aus; wie das geht, steht in der Anleitung.",
                signOut = "Abmelden",
                toTraining = "Dein Training",
                connectTitle = "Handy verbinden",
                connectSteps =
                    listOf(
                        "Öffne Liora auf dem Handy.",
                        "Geh zu Einstellungen › Synchronisierung › Dein Server.",
                        "Tippe auf „Code scannen“ und halte es hierher.",
                    ),
                connectTyping = "Oder gib das hier ein",
                connectAddress = "Adresse",
                connectCode = "Code",
                connectQr = "QR-Code zum Verbinden eines Handys",
                connectLocal =
                    "Als „localhost“ findet kein Handy den Server. Öffne diese Seite unter der Adresse, die der " +
                        "Server in deinem Netz hat, dann steht sie auch im Code.",
                devicesTitle = "Deine Handys",
                devicesNone = "Noch keins. Das erste bringt sein ganzes Training mit.",
                deviceSeen = { "Zuletzt hier: $it" },
                deviceDisconnect = "Trennen",
                deviceDisconnectBody =
                    "Es synchronisiert dann nicht mehr mit diesem Server. Hier und auf dem Handy bleibt alles, und " +
                        "du kannst es wieder verbinden.",
                backupsTitle = "Backups",
                backupsBody =
                    "Jede Nacht um 3, wenn sich etwas geändert hat. Die letzten 7 Tage, 4 Wochen und 12 Monate " +
                        "bleiben, und jedes lässt sich auf einem Handy unter Einstellungen › Deine Daten " +
                        "wiederherstellen.",
                backupsNone = "Das erste entsteht heute Nacht.",
                backupsNow = "Jetzt sichern",
                backupsAll = { "Alle $it Backups" },
                backupsDownload = "Herunterladen",
                backupsFailed =
                    "Das letzte Backup hat nicht geklappt. Warum, steht im Protokoll des Servers; oft ist die " +
                        "Festplatte voll. Der Server versucht es weiter.",
                hereTitle = "Was hier liegt",
                hereWorkouts = "Trainings",
                hereRoutines = "Routinen",
                hereLast = "Letztes Training",
                hereNone = "Noch nichts",
                newerPhone =
                    "Auf einem Handy läuft ein neueres Liora als auf diesem Server. Deine Handys synchronisieren " +
                        "sich weiter, aber der Server kann Neues erst lesen, wenn du ihn aktualisierst.",
                scannedTitle = "Fast geschafft",
                scannedBody =
                    "Dieser Code ist für Liora gedacht, nicht für die Kamera. Öffne Liora auf dem Handy, geh zu " +
                        "Einstellungen › Synchronisierung › Dein Server und scanne ihn dort.",
                problems =
                    mapOf(
                        Problem.WrongCode to
                            "Das ist nicht der Einrichtungscode. Nimm den neuesten aus dem Protokoll des Servers.",
                        Problem.WrongPassword to "Das ist nicht das Passwort.",
                        Problem.PasswordTooShort to "Nimm mindestens 10 Zeichen.",
                        Problem.PasswordTooLong to "Das ist zu lang. Bei 200 Zeichen ist Schluss.",
                        Problem.PasswordsDiffer to "Die beiden Passwörter sind nicht gleich.",
                        Problem.TooManyTries to
                            "Zu viele falsche Versuche. Warte zehn Minuten und versuch es noch einmal.",
                    ),
                agents = AgentTexts.German,
            )
    }
}
