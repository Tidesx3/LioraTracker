package app.liora.server.http

import app.liora.server.LioraServer
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.HttpResponse
import io.ktor.http.parameters
import io.ktor.server.testing.ApplicationTestBuilder

/** Made up, and only ever of servers that live as long as a test. */
const val PASSWORD = "correct horse"

/** One that keeps its cookies, and shows where it's sent instead of going there. */
fun ApplicationTestBuilder.browser() =
    createClient {
        install(HttpCookies)
        followRedirects = false
    }

suspend fun ApplicationTestBuilder.signedIn(server: LioraServer): HttpClient {
    server.password.set(PASSWORD)
    return browser().also { it.signIn() }
}

suspend fun HttpClient.signIn(password: String = PASSWORD): HttpResponse =
    submitForm("/sign-in", parameters { append("password", password) })
