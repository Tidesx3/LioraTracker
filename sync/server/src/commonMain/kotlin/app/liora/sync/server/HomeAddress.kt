package app.liora.sync.server

import app.liora.core.data.sync.PairingCode
import app.liora.core.data.sync.PairingResult.BadAddress
import io.ktor.http.URLParserException
import io.ktor.http.URLProtocol
import io.ktor.http.Url

/** Where a server is reached: a scheme, a host and maybe a port, e.g. `http://192.168.1.10:5467`. */
internal data class HomeAddress(
    val url: String,
    /** Likely in the home network, so Android wants the user's permission to reach it. */
    val atHome: Boolean,
) {
    internal class Invalid(
        val reason: BadAddress.Reason,
    ) : Exception("Not an address to sync with: $reason")

    companion object {
        /** The port a Liora server listens on: LIOR on a phone's keys. */
        const val PORT = 5467

        /**
         * The address as people type it: `192.168.1.10`, `liora.local:5467`, `https://liora.example.ts.net`.
         * Without a scheme it's plain HTTP on Liora's port at home, and HTTPS anywhere else. Throws [Invalid] for
         * what isn't one, and for plain HTTP across the internet, where anyone on the way could read along.
         */
        fun parse(typed: String): HomeAddress {
            val text = typed.trim()
            val hasScheme = "://" in text
            val url = web(if (hasScheme) text else "http://$text") ?: throw Invalid(BadAddress.Reason.NotAnAddress)
            val host = url.host.lowercase()
            val private = isPrivate(host)
            val secure = if (hasScheme) url.protocol == URLProtocol.HTTPS else !private
            if (!secure && !private) throw Invalid(BadAddress.Reason.NeedsHttps)
            val port =
                when {
                    url.specifiedPort != 0 -> ":${url.specifiedPort}"
                    hasScheme || secure -> ""
                    else -> ":$PORT"
                }
            return HomeAddress("${if (secure) "https" else "http"}://$host$port", atHome = isAtHome(host))
        }

        /** [text] as an address a browser could open; null when it isn't one. */
        private fun web(text: String): Url? {
            // Ktor takes an address without a host for this machine.
            if (text.substringAfter("://").isBlank()) return null
            val url =
                try {
                    Url(text)
                } catch (_: URLParserException) {
                    return null
                }
            val known = url.protocol == URLProtocol.HTTP || url.protocol == URLProtocol.HTTPS
            return url.takeIf { known && HOST.matches(it.host.lowercase().removeSurrounding("[", "]")) }
        }

        /** What a server's QR code says, `http://192.168.1.10:5467/pair#ABCD-EFGH`; null for any other. */
        fun scanned(text: String): PairingCode? {
            val page = text.substringBefore('#')
            val code = text.substringAfter('#', missingDelimiterValue = "")
            if (!page.endsWith(ServerProtocol.PAIR_PAGE) || code.isBlank()) return null
            return try {
                PairingCode(parse(page.removeSuffix(ServerProtocol.PAIR_PAGE)).url, code)
            } catch (_: Invalid) {
                null
            }
        }

        /** Nobody on the internet is at this address: plain HTTP to it stays at home, or inside a VPN. */
        private fun isPrivate(host: String): Boolean =
            isAtHome(host) || host.endsWith(TAILSCALE) || host == "localhost" || host.startsWith("127.")

        private fun isAtHome(host: String): Boolean {
            val ipv6 = host.removeSurrounding("[", "]").takeIf { ':' in it }
            return when {
                ipv6 != null -> HOME_IPV6.any { ipv6.startsWith(it) }

                IPV4.matches(host) -> HOME_IPV4.any { host.startsWith(it) }

                host == "localhost" -> false

                // A bare name, as a router gives its devices, or one of the endings kept for home networks.
                else -> '.' !in host || HOME_NAMES.any { host.endsWith(it) }
            }
        }

        private const val TAILSCALE = ".ts.net"
        private val HOME_NAMES = listOf(".local", ".lan", ".home", ".internal", ".home.arpa", ".fritz.box")
        private val IPV4 = Regex("""\d+(?:\.\d+){3}""")

        // The last is shared address space, which Tailscale gives its devices.
        private val HOME_IPV4 =
            listOf("10.", "192.168.", "169.254.") + (16..31).map { "172.$it." } + (64..127).map { "100.$it." }
        private val HOME_IPV6 = listOf("fc", "fd", "fe8", "fe9", "fea", "feb")
        private val HOST = Regex("[a-z0-9:._-]*[a-z0-9][a-z0-9:._-]*")
    }
}
