package app.liora.server.http

import app.liora.core.data.backup.ChangeKind
import app.liora.core.data.backup.ChangedThing
import app.liora.core.data.backup.CopyPart
import app.liora.server.agents.Changer
import app.liora.server.agents.LoggedChange
import kotlinx.html.ButtonType
import kotlinx.html.FORM
import kotlinx.html.FlowContent
import kotlinx.html.HTML
import kotlinx.html.InputType
import kotlinx.html.UL
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.li
import kotlinx.html.main
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.section
import kotlinx.html.small
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.ul
import kotlin.time.Instant

/** What agents changed lately, each with the way back. Nothing until there's something. */
internal fun FlowContent.changes(
    texts: Texts,
    home: Home,
) {
    if (home.changes.isEmpty()) return
    val words = texts.agents
    section("pane") {
        h2 { +words.changesTitle }
        p { +words.changesBody }
        ul("rows") { home.changes.take(CHANGES_IN_SIGHT).forEach { change(texts, it) } }
        val more = home.changes.drop(CHANGES_IN_SIGHT)
        if (more.isNotEmpty()) {
            details("more") {
                summary {
                    span { +words.changesMore(more.size) }
                    chevron()
                }
                ul("rows") { more.forEach { change(texts, it) } }
            }
        }
    }
}

private fun UL.change(
    texts: Texts,
    change: LoggedChange,
) = li(if (change.undone != null) "undone" else null) {
    val words = texts.agents
    details {
        summary {
            div {
                span("headline") { +words.headline(change) }
                small {
                    +(if (change.by.id == Changer.ThePage.id) words.byYou else change.by.name)
                    +" · "
                    +texts.moment(change.at)
                    if (change.undone != null) +" · ${words.undone}"
                }
            }
            chevron()
        }
        if (change.things.size > 1 && change.things.any { it.hasName }) things(texts, change.things)
        when {
            change.canTurn -> {
                turn(change.id, again = change.undone != null) {
                    button(type = ButtonType.submit, classes = "tonal") {
                        +(if (change.undone == null) words.undo else words.redo)
                    }
                }
            }

            change.undone == null -> {
                p { +words.undoTooLate }
            }
        }
    }
}

/** The way to undo a change, or to make an undone one again. */
private fun FlowContent.turn(
    change: String,
    again: Boolean,
    fields: FORM.() -> Unit,
) = post("/changes/$change/${if (again) REDO else UNDO}", fields)

/** The things in a change, by their names as far as they have one. */
private fun FlowContent.things(
    texts: Texts,
    things: List<ChangedThing>,
) {
    val (named, others) = things.partition { it.hasName }
    ul("things") {
        named.take(MOST_THINGS).forEach { thing ->
            li {
                +texts.agents.named(thing)
                thing.at?.let { small { +" ${texts.day(Instant.fromEpochMilliseconds(it))}" } }
            }
        }
        others.groupBy { it.part }.forEach { (part, unnamed) -> li { +texts.agents.several(part, unnamed.size) } }
        if (named.size > MOST_THINGS) li { +texts.agents.andMore }
    }
}

/** "Routine “Push” changed · 2 workouts deleted". */
internal fun AgentTexts.headline(change: LoggedChange): String {
    val groups =
        change.things.groupBy { it.part to it.kind }.map { (group, things) ->
            val (part, kind) = group
            val only = things.singleOrNull()?.takeIf { it.hasName }
            "${if (only == null) several(part, things.size) else named(only)} ${did(kind)}"
        }
    val shown = if (groups.size > GROUPS_NAMED) groups.take(GROUPS_NAMED) + andMore else groups
    return shown.joinToString(" · ")
}

private fun AgentTexts.named(thing: ChangedThing) = "${one.getValue(thing.part)} ${quoted(thing.name.orEmpty())}"

/** "2 workouts", or just "Workout" for one; settings aren't counted. */
private fun AgentTexts.several(
    part: CopyPart,
    count: Int,
) = if (count == 1 || part == CopyPart.Settings) one.getValue(part) else "$count ${several.getValue(part)}"

private fun AgentTexts.did(kind: ChangeKind): String =
    when (kind) {
        ChangeKind.Added -> added
        ChangeKind.Changed -> changed
        ChangeKind.Deleted -> deleted
    }

/** Whether its name is one the user gave it: a measurement's and a photo's are Liora's own words for them. */
private val ChangedThing.hasName: Boolean
    get() = name != null && part !in setOf(CopyPart.Measurements, CopyPart.Photos, CopyPart.Settings)

/** Something a change touched was changed again since, which would be lost too: the user decides. */
internal fun HTML.changedSincePage(
    texts: Texts,
    change: String,
    again: Boolean,
    things: List<ChangedThing>,
) = page(texts, texts.agents.sinceTitle) {
    val words = texts.agents
    main("doorway") {
        section("pane") {
            logo()
            h1 { +words.sinceTitle }
            p { +(if (again) words.sinceRedoBody else words.sinceBody) }
            things(texts, things)
            turn(change, again) {
                input(InputType.hidden, name = FORCE) { value = "true" }
                button(
                    type = ButtonType.submit,
                    classes = "danger",
                ) { +(if (again) words.sinceRedo else words.sinceUndo) }
            }
            a(href = SERVER_PAGE, classes = "tonal") { +words.sinceLeave }
        }
    }
}

/** Something that can't be done, and the way back. */
internal fun HTML.cantPage(
    texts: Texts,
    why: String,
) = page(texts, texts.agents.changesTitle) {
    main("doorway") {
        section("pane") {
            logo()
            p("problem") {
                role = "alert"
                +why
            }
            a(href = SERVER_PAGE, classes = "tonal") { +texts.agents.done }
        }
    }
}

internal const val FORCE = "force"
internal const val UNDO = "undo"
internal const val REDO = "redo"
private const val CHANGES_IN_SIGHT = 3
private const val GROUPS_NAMED = 2
private const val MOST_THINGS = 20
