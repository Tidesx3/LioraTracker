package app.liora.server.http

import app.liora.core.model.FinishedWorkout
import app.liora.server.access.AccessEntity
import app.liora.server.agents.LoggedChange
import app.liora.server.backup.BackupFile
import app.liora.server.version
import app.liora.sync.server.ServerProtocol
import kotlinx.html.ButtonType
import kotlinx.html.DL
import kotlinx.html.FlowContent
import kotlinx.html.HTML
import kotlinx.html.UL
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.dd
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.dt
import kotlinx.html.h2
import kotlinx.html.header
import kotlinx.html.id
import kotlinx.html.img
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.main
import kotlinx.html.ol
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.script
import kotlinx.html.section
import kotlinx.html.small
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.svg
import kotlinx.html.ul
import kotlinx.html.unsafe
import java.text.NumberFormat
import kotlin.time.Instant

/** What the home page shows. */
@Suppress("LongParameterList") // one per thing on the page
internal class Home(
    val address: String,
    val code: String,
    val devices: List<AccessEntity>,
    val agents: List<AccessEntity>,
    /** What agents changed, newest first. */
    val changes: List<LoggedChange>,
    val backups: List<BackupFile>,
    val backupFailed: Boolean,
    val newerPhone: Boolean,
    val workouts: List<FinishedWorkout>,
    val routines: Int,
    val now: Instant,
) {
    /** Changes when the page should show something else: a phone connected, the code was used, workouts came in. */
    fun state(): String =
        listOf(
            code,
            devices.map { it.id },
            agents.map { it.id to it.hasBeenHere },
            changes.map { it.id to it.undone?.at },
            backups.size,
            backupFailed,
            newerPhone,
            workouts.size,
            routines,
        ).hashCode().toString()
}

/** A page opened on the server's own machine doesn't know where others find it. */
internal fun isLocal(address: String): Boolean {
    val host = address.substringAfter("://")
    return host.startsWith("localhost") || host.startsWith("127.")
}

internal fun HTML.homePage(
    texts: Texts,
    home: Home,
) = page(texts, "Liora") {
    attributes["data-state"] = home.state()
    header("top") {
        logo()
        span("name") { +"Liora" }
        span("version") { +version() }
        a(href = "/", classes = "tonal") { +texts.toTraining }
        post("/sign-out") { button(type = ButtonType.submit, classes = "plain") { +texts.signOut } }
    }
    main("home") {
        if (home.newerPhone) notice(texts.newerPhone)
        if (home.backupFailed) notice(texts.backupsFailed)
        connect(texts, home)
        div("column") {
            here(texts, home)
            devices(texts, home)
            agents(texts, home)
            changes(texts, home)
            backups(texts, home)
        }
    }
    script(src = "/web/home.js") { attributes["defer"] = "" }
}

private fun FlowContent.connect(
    texts: Texts,
    home: Home,
) = section("pane connect") {
    h2 { +texts.connectTitle }
    if (isLocal(home.address)) {
        p { +texts.connectLocal }
    } else {
        val qr = QrCode.of("${home.address}${ServerProtocol.PAIR_PAGE}#${home.code}")
        div("qr") {
            role = "img"
            attributes["aria-label"] = texts.connectQr
            svg {
                attributes["viewBox"] = "0 0 ${qr.size} ${qr.size}"
                attributes["shape-rendering"] = "crispEdges"
                // Only numbers and SVG's own letters, made above.
                unsafe { +"<path d=\"${qr.path}\"/>" }
            }
        }
        ol { texts.connectSteps.forEach { step -> li { +step } } }
    }
    p("quiet") { +texts.connectTyping }
    dl("typed") {
        entry(texts.connectAddress, home.address)
        entry(texts.connectCode, home.code, "code")
    }
}

private fun FlowContent.here(
    texts: Texts,
    home: Home,
) = section("pane") {
    h2 { +texts.hereTitle }
    val numbers = NumberFormat.getIntegerInstance(texts.locale)
    dl("stats") {
        entry(texts.hereWorkouts, numbers.format(home.workouts.size))
        entry(texts.hereRoutines, numbers.format(home.routines))
        entry(texts.hereLast, home.workouts.maxOfOrNull { it.startedAt }?.let { texts.day(it) } ?: texts.hereNone)
    }
}

private fun FlowContent.devices(
    texts: Texts,
    home: Home,
) = section("pane") {
    h2 { +texts.devicesTitle }
    if (home.devices.isEmpty()) {
        p { +texts.devicesNone }
        return@section
    }
    ul("rows") {
        for (device in home.devices) {
            li {
                details {
                    summary {
                        div {
                            span("headline") { +device.name }
                            small { +texts.deviceSeen(texts.moment(Instant.fromEpochMilliseconds(device.lastSeenAt))) }
                        }
                        chevron()
                    }
                    p { +texts.deviceDisconnectBody }
                    post("/devices/${device.id}/disconnect") {
                        button(type = ButtonType.submit, classes = "danger") { +texts.deviceDisconnect }
                    }
                }
            }
        }
    }
}

private fun FlowContent.backups(
    texts: Texts,
    home: Home,
) = section("pane") {
    h2 { +texts.backupsTitle }
    p { +texts.backupsBody }
    val newest = home.backups.firstOrNull()
    if (newest == null) {
        p("quiet") { +texts.backupsNone }
    } else {
        ul("rows") { backup(texts, newest) }
        if (home.backups.size > 1) {
            details("more") {
                summary {
                    span { +texts.backupsAll(home.backups.size) }
                    chevron()
                }
                ul("rows") { home.backups.drop(1).forEach { backup(texts, it) } }
            }
        }
    }
    post("/backups") { button(type = ButtonType.submit, classes = "tonal") { +texts.backupsNow } }
}

private fun UL.backup(
    texts: Texts,
    backup: BackupFile,
) = li {
    div("row") {
        div {
            span("headline") { +texts.moment(backup.madeAt) }
            small { +texts.size(backup.bytes) }
        }
        a(href = "/backups/${backup.name}", classes = "plain") {
            attributes["aria-label"] = "${texts.backupsDownload}: ${texts.moment(backup.madeAt)}"
            +texts.backupsDownload
        }
    }
}

/** A name and its value, in a box of their own so they stay together. */
private fun DL.entry(
    name: String,
    value: String,
    classes: String? = null,
) {
    val list = this
    div {
        list.dt { +name }
        list.dd(classes) { +value }
    }
}
