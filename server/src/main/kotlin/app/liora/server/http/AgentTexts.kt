package app.liora.server.http

import app.liora.core.data.backup.CopyPart

/** The words for AI agents and what they changed, in each language. */
@Suppress("LongParameterList") // one per text
internal class AgentTexts(
    val title: String,
    val none: String,
    val connect: String,
    val name: String,
    val mayTitle: String,
    val mayWrite: String,
    val mayWriteHint: String,
    val mayRead: String,
    val mayReadHint: String,
    val connectButton: String,
    val neverHere: String,
    val writes: String,
    val reads: String,
    val disconnectBody: String,
    val connecting: (String) -> String,
    val tokenOnce: String,
    val claudeBody: String,
    val hermesBody: String,
    val otherTitle: String,
    val otherBody: String,
    val token: String,
    val copy: String,
    val copied: String,
    val local: String,
    val waiting: (String) -> String,
    val here: (String) -> String,
    val done: String,
    val changesTitle: String,
    val changesBody: String,
    val changesMore: (Int) -> String,
    /** One thing of each kind, and several of them. */
    val one: Map<CopyPart, String>,
    val several: Map<CopyPart, String>,
    val quoted: (String) -> String,
    val added: String,
    val changed: String,
    val deleted: String,
    val andMore: String,
    val byYou: String,
    val undone: String,
    val undo: String,
    val redo: String,
    val sinceTitle: String,
    val sinceBody: String,
    val sinceUndo: String,
    val sinceRedoBody: String,
    val sinceRedo: String,
    val sinceLeave: String,
    val undoTooLate: String,
    val undoNoCopy: String,
) {
    companion object {
        val English =
            AgentTexts(
                title = "AI agents",
                none =
                    "Let Claude, Hermes or another agent read your training here and work on it with you: “How was " +
                        "my week?”, “Make me a new push day.”",
                connect = "Connect an agent",
                name = "Name",
                mayTitle = "What it may do",
                mayWrite = "Read and change",
                mayWriteHint = "Everything you can change yourself. You can undo each change here.",
                mayRead = "Only read",
                mayReadHint = "It sees everything and changes nothing.",
                connectButton = "Connect",
                neverHere = "Hasn’t been here yet",
                writes = "Reads and changes",
                reads = "Only reads",
                disconnectBody = "Its token stops working. What it changed stays, and can still be undone here.",
                connecting = { "Connect $it" },
                tokenOnce =
                    "This holds the agent’s own token, and it’s only shown now. Whoever has it gets at your " +
                        "training, so keep it to yourself.",
                claudeBody = "Run this in a terminal, then start Claude Code anew.",
                hermesBody = "Add this to ~/.hermes/config.yaml, then send /reload-mcp in a chat.",
                otherTitle = "Another agent",
                otherBody = "Any that speaks MCP over HTTP needs these two. For scripts, the same is a REST API.",
                token = "Token",
                copy = "Copy",
                copied = "Copied",
                local =
                    "“localhost” only works for an agent on the server’s own machine. For any other, open this page " +
                        "at the server’s address in your network first.",
                waiting = { "Waiting for $it to say hello …" },
                here = { "$it is here. Ask it how your week was." },
                done = "Done",
                changesTitle = "What agents changed",
                changesBody = "Each change can be undone for 30 days.",
                changesMore = { "$it more" },
                one =
                    mapOf(
                        CopyPart.Workouts to "Workout",
                        CopyPart.Routines to "Routine",
                        CopyPart.Folders to "Folder",
                        CopyPart.Exercises to "Exercise",
                        CopyPart.Measurements to "Measurement",
                        CopyPart.Photos to "Photo",
                        CopyPart.Gyms to "Gym",
                        CopyPart.Settings to "Settings",
                    ),
                several =
                    mapOf(
                        CopyPart.Workouts to "workouts",
                        CopyPart.Routines to "routines",
                        CopyPart.Folders to "folders",
                        CopyPart.Exercises to "exercises",
                        CopyPart.Measurements to "measurements",
                        CopyPart.Photos to "photos",
                        CopyPart.Gyms to "gyms",
                        CopyPart.Settings to "Settings",
                    ),
                quoted = { "“$it”" },
                added = "added",
                changed = "changed",
                deleted = "deleted",
                andMore = "and more",
                byYou = "You",
                undone = "undone",
                undo = "Undo",
                redo = "Redo",
                sinceTitle = "Changed again since",
                sinceBody = "Undoing this takes back what happened to these afterwards, too:",
                sinceUndo = "Undo anyway",
                sinceRedoBody = "Making this change again replaces what happened to these afterwards:",
                sinceRedo = "Redo anyway",
                sinceLeave = "Leave it",
                undoTooLate = "That can’t be undone any more. Backups go back further.",
                undoNoCopy =
                    "The server couldn’t make a copy first, so nothing was changed. Its disk may be full; its log " +
                        "says why.",
            )

        val German =
            AgentTexts(
                title = "KI-Agenten",
                none =
                    "Lass Claude, Hermes oder einen anderen Agenten hier dein Training lesen und mit dir daran " +
                        "arbeiten: „Wie war meine Woche?“, „Bau mir einen neuen Push-Tag.“",
                connect = "Agenten verbinden",
                name = "Name",
                mayTitle = "Was der Agent darf",
                mayWrite = "Lesen und ändern",
                mayWriteHint = "Alles, was du auch ändern kannst. Jede Änderung machst du hier rückgängig.",
                mayRead = "Nur lesen",
                mayReadHint = "Sieht alles, ändert nichts.",
                connectButton = "Verbinden",
                neverHere = "War noch nicht hier",
                writes = "Liest und ändert",
                reads = "Liest nur",
                disconnectBody =
                    "Sein Token gilt dann nicht mehr. Was er geändert hat, bleibt und lässt sich hier weiter " +
                        "rückgängig machen.",
                connecting = { "$it verbinden" },
                tokenOnce =
                    "Hier steht der Token des Agenten, und zwar nur jetzt. Wer ihn hat, kommt an dein Training, also " +
                        "behalt ihn für dich.",
                claudeBody = "Führ das in einem Terminal aus und starte Claude Code danach neu.",
                hermesBody = "Kommt in ~/.hermes/config.yaml. Danach im Chat /reload-mcp senden.",
                otherTitle = "Ein anderer Agent",
                otherBody =
                    "Wer MCP über HTTP spricht, braucht nur diese beiden. Für Skripte gibt es dasselbe als REST-API.",
                token = "Token",
                copy = "Kopieren",
                copied = "Kopiert",
                local =
                    "„localhost“ geht nur für einen Agenten auf dem Server selbst. Für alle anderen öffne diese " +
                        "Seite erst unter der Adresse, die der Server in deinem Netz hat.",
                waiting = { "Warte darauf, dass $it sich meldet …" },
                here = { "$it ist da. Frag doch gleich, wie deine Woche war." },
                done = "Fertig",
                changesTitle = "Was Agenten geändert haben",
                changesBody = "Jede Änderung lässt sich 30 Tage lang rückgängig machen.",
                changesMore = { "$it weitere" },
                one =
                    mapOf(
                        CopyPart.Workouts to "Workout",
                        CopyPart.Routines to "Routine",
                        CopyPart.Folders to "Ordner",
                        CopyPart.Exercises to "Übung",
                        CopyPart.Measurements to "Messwert",
                        CopyPart.Photos to "Foto",
                        CopyPart.Gyms to "Studio",
                        CopyPart.Settings to "Einstellungen",
                    ),
                several =
                    mapOf(
                        CopyPart.Workouts to "Workouts",
                        CopyPart.Routines to "Routinen",
                        CopyPart.Folders to "Ordner",
                        CopyPart.Exercises to "Übungen",
                        CopyPart.Measurements to "Messwerte",
                        CopyPart.Photos to "Fotos",
                        CopyPart.Gyms to "Studios",
                        CopyPart.Settings to "Einstellungen",
                    ),
                quoted = { "„$it“" },
                added = "hinzugefügt",
                changed = "geändert",
                deleted = "gelöscht",
                andMore = "und mehr",
                byYou = "Du",
                undone = "rückgängig gemacht",
                undo = "Rückgängig",
                redo = "Wiederholen",
                sinceTitle = "Seitdem noch einmal geändert",
                sinceBody = "Machst du das rückgängig, geht auch verloren, was hiermit später passiert ist:",
                sinceUndo = "Trotzdem rückgängig",
                sinceRedoBody = "Wiederholst du die Änderung, ersetzt sie, was hiermit später passiert ist:",
                sinceRedo = "Trotzdem wiederholen",
                sinceLeave = "So lassen",
                undoTooLate = "Das lässt sich nicht mehr rückgängig machen. Die Backups reichen weiter zurück.",
                undoNoCopy =
                    "Der Server konnte vorher keine Kopie machen, also wurde nichts geändert. Vielleicht ist die " +
                        "Festplatte voll; das Protokoll sagt, warum.",
            )
    }
}
