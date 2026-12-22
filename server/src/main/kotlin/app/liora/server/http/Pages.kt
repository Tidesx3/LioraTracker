package app.liora.server.http

import kotlinx.html.BODY
import kotlinx.html.FORM
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.body
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.id
import kotlinx.html.img
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.lang
import kotlinx.html.link
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.section
import kotlinx.html.small
import kotlinx.html.span
import kotlinx.html.title

/** One card in the middle, for getting in. */
internal fun BODY.doorway(
    title: String,
    body: String?,
    action: String,
    fields: FORM.() -> Unit,
) = main("doorway") {
    section("pane") {
        logo()
        h1 { +title }
        if (body != null) p { +body }
        post(action, fields)
    }
}

internal fun FlowContent.post(
    action: String,
    content: FORM.() -> Unit,
) = form(action = action, method = FormMethod.post) { content() }

internal fun FlowContent.field(
    name: String,
    of: String,
    hint: String? = null,
    input: FlowContent.() -> Unit,
) = div("field") {
    label {
        htmlFor = of
        +name
    }
    input()
    if (hint != null) small { +hint }
}

internal fun FlowContent.problem(
    texts: Texts,
    problem: Problem?,
) {
    if (problem == null) return
    p("problem") {
        role = "alert"
        +texts.problems.getValue(problem)
    }
}

internal fun FlowContent.notice(text: String) =
    p("pane notice") {
        role = "status"
        +text
    }

/** Shows that a line opens. */
internal fun FlowOrPhrasingContent.chevron() = span("chevron") { attributes["aria-hidden"] = "true" }

internal fun FlowContent.logo() = span("logo") { img(src = "/web/logo.png", alt = "") }

internal fun HTML.page(
    texts: Texts,
    title: String,
    content: BODY.() -> Unit,
) {
    lang = texts.locale.language
    head {
        meta(charset = "utf-8")
        meta(name = "viewport", content = "width=device-width, initial-scale=1")
        meta(name = "color-scheme", content = "dark light")
        meta(name = "robots", content = "noindex")
        title(if (title == "Liora") title else "$title · Liora")
        link(rel = "icon", href = "/web/logo.png", type = "image/png")
        link(rel = "stylesheet", href = "/web/style.css")
    }
    body {
        id = "page"
        content()
    }
}
