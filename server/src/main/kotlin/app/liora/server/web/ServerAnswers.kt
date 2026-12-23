package app.liora.server.web

import app.liora.core.data.backup.ChangeKind
import app.liora.core.data.backup.ChangedThing
import app.liora.core.data.backup.CopyPart
import app.liora.core.data.sync.SyncProblem
import app.liora.core.model.SyncStore
import app.liora.server.access.AccessEntity
import app.liora.server.agents.Changer
import app.liora.server.agents.LoggedChange
import app.liora.server.http.QrCode
import app.liora.server.http.isLocal
import app.liora.server.operations.Desk
import app.liora.server.operations.KeySerializer
import app.liora.server.operations.Refusal
import app.liora.server.version
import app.liora.sync.server.ServerProtocol
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** What the page about the server itself shows: who's connected, what was changed, and the backups. */
@Serializable
internal class ServerPage(
    /** Where phones and agents find the server. */
    val address: String,
    /** Lets a phone in, once. */
    val code: String,
    /** The two of them to scan; none on the server's own machine, whose address there is no use elsewhere. */
    val qr: QrDrawing?,
    val phones: List<Connected>,
    val agents: List<Connected>,
    /** What was changed here lately, by agents and on these pages, newest first. */
    val changes: List<ChangeMade>,
    /** Newest first. */
    val backups: List<BackupKept>,
    /** The last one couldn't be made. */
    val backupFailed: Boolean,
    /** A phone runs a newer Liora than the server, which can't read what it sends then. */
    val newerPhone: Boolean,
    val version: String,
)

@Serializable
internal class QrDrawing(
    /** How many squares a side has. */
    val size: Int,
    /** The dark ones, as an SVG path. */
    val path: String,
)

/** A phone or an agent. */
@Serializable
internal class Connected(
    val id: String,
    val name: String,
    /** When it was last here; none before its first time. */
    val seen: String?,
    val mayWrite: Boolean,
)

@Serializable
internal class ChangeMade(
    val id: String,
    val at: String,
    /** The agent's name; none for the user, on these pages. */
    val by: String?,
    val things: List<ThingChanged>,
    val undone: Boolean,
    /** Whether it can still be undone, or made again. */
    val canTurn: Boolean,
)

@Serializable
internal class ThingChanged(
    val what: Part,
    val did: Did,
    /** What it's called, as far as it has a name. */
    val name: String?,
    /** The day a workout, a measurement or a photo is from. */
    val day: String?,
    val id: String,
)

@Serializable
internal class BackupKept(
    /** What to download it by. */
    val name: String,
    val at: String,
    val bytes: Long,
)

/** An agent let in just now, and its token, which nobody can read again. */
@Serializable
internal class AgentLetIn(
    val id: String,
    val token: String,
)

/** Something couldn't be done: [why] for the page to say it, [message] in English for what it has no words for. */
@Serializable
internal class Refused(
    val why: Refusal,
    val message: String,
)

internal object PartKey : KeySerializer<CopyPart>("Part", CopyPart.entries, { it.name.lowercase() })

internal object DidKey : KeySerializer<ChangeKind>("Did", ChangeKind.entries, { it.name.lowercase() })

internal typealias Part =
    @Serializable(with = PartKey::class)
    CopyPart
internal typealias Did =
    @Serializable(with = DidKey::class)
    ChangeKind

/** For a page opened at [address]. */
internal suspend fun Desk.serverForWeb(address: String): ServerPage {
    val code = server.pairingCode.show().text
    val changes = server.changes.last(CHANGES_SHOWN).first()
    return ServerPage(
        address = address,
        code = code,
        qr =
            QrCode
                .takeUnless { isLocal(address) }
                ?.of("$address${ServerProtocol.PAIR_PAGE}#$code")
                ?.let { QrDrawing(it.size, it.path) },
        phones =
            server.access.devices
                .first()
                .map { connected(it, seen = true) },
        agents =
            server.access.agents
                .first()
                .map { connected(it, seen = it.hasBeenHere) },
        changes = changes.map { shown(it) },
        backups = server.backups.all().map { BackupKept(it.name, clockTime(it.madeAt), it.bytes) },
        backupFailed = server.backups.failed,
        newerPhone = newerPhone(),
        version = version(),
    )
}

/** A phone sent something only a newer Liora can read. */
internal suspend fun Desk.newerPhone(): Boolean =
    liora.sync
        .state(SyncStore.HomeServer)
        .first()
        .problem == SyncProblem.NewerApp

private fun Desk.connected(
    access: AccessEntity,
    seen: Boolean,
) = Connected(
    id = access.id,
    name = access.name,
    seen = clockTime(Instant.fromEpochMilliseconds(access.lastSeenAt)).takeIf { seen },
    mayWrite = access.mayWrite,
)

private suspend fun Desk.shown(change: LoggedChange) =
    ChangeMade(
        id = change.id,
        at = clockTime(change.at),
        by = change.by.name.takeIf { change.by.id != Changer.ThePage.id },
        things = liora.named(change.things, language).map { shown(it) },
        undone = change.undone != null,
        canTurn = change.canTurn,
    )

private fun Desk.shown(thing: ChangedThing) =
    ThingChanged(
        what = thing.part,
        did = thing.kind,
        // A measurement's and a photo's are Liora's own words for them, which the page has too.
        name = thing.name.takeIf { thing.part !in NAMELESS },
        day = thing.at?.let { dayOf(Instant.fromEpochMilliseconds(it)).toString() },
        id = thing.id,
    )

private val NAMELESS = setOf(CopyPart.Measurements, CopyPart.Photos, CopyPart.Settings)
private const val CHANGES_SHOWN = 30
