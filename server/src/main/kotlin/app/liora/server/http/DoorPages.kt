package app.liora.server.http

import app.liora.server.access.Password
import kotlinx.html.ButtonType
import kotlinx.html.HTML
import kotlinx.html.InputType
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.h1
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.main
import kotlinx.html.p
import kotlinx.html.section

/** [code] is what was typed before, so a password that didn't fit doesn't cost it. */
internal fun HTML.setupPage(
    texts: Texts,
    problem: Problem? = null,
    code: String = "",
) = page(texts, texts.setupTitle) {
    doorway(texts.setupTitle, texts.setupBody, "/setup") {
        problem(texts, problem)
        field(texts.setupCode, "code") {
            input(InputType.text, name = "code") {
                attributes["id"] = "code"
                attributes["autocapitalize"] = "characters"
                autoComplete = "off"
                placeholder = "XXXX-XXXX"
                value = code
                required = true
                autoFocus = code.isEmpty()
            }
        }
        field(texts.setupPassword, "password", hint = texts.setupPasswordHint) {
            input(InputType.password, name = "password") {
                attributes["id"] = "password"
                attributes["autocomplete"] = "new-password"
                minLength = Password.MIN_LENGTH.toString()
                required = true
            }
        }
        field(texts.setupRepeat, "repeat") {
            input(InputType.password, name = "repeat") {
                attributes["id"] = "repeat"
                attributes["autocomplete"] = "new-password"
                required = true
            }
        }
        button(type = ButtonType.submit, classes = "main") { +texts.setupButton }
    }
}

internal fun HTML.signInPage(
    texts: Texts,
    problem: Problem? = null,
) = page(texts, texts.signInTitle) {
    doorway(texts.signInTitle, body = null, action = "/sign-in") {
        problem(texts, problem)
        field(texts.signInPassword, "password") {
            input(InputType.password, name = "password") {
                attributes["id"] = "password"
                attributes["autocomplete"] = "current-password"
                required = true
                autoFocus = true
            }
        }
        button(type = ButtonType.submit, classes = "main") { +texts.signInButton }
        p("quiet") { +texts.signInForgot }
    }
}

/** For whoever scans the code with the camera instead of with Liora. */
internal fun HTML.scannedPage(texts: Texts) =
    page(texts, texts.scannedTitle) {
        main("doorway") {
            section("pane") {
                logo()
                h1 { +texts.scannedTitle }
                p { +texts.scannedBody }
            }
        }
    }
