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
    val scannedTitle: String,
    val scannedBody: String,
    val problems: Map<Problem, String>,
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
            )
    }
}
