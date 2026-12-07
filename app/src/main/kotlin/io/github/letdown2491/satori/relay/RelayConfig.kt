package io.github.letdown2491.satori.relay

import kotlinx.serialization.Serializable

enum class LocalRelayWritePolicy { OWN_NOTES, TAGGED, ALL_NOTES }

@Serializable
data class LocalRelayConfig(
    val url: String,
    val enabled: Boolean = true,
    val writePolicy: LocalRelayWritePolicy = LocalRelayWritePolicy.OWN_NOTES,
    val kinds: Set<Int> = setOf(1, 1059, 9735)
)

enum class RelaySetType(val displayName: String, val eventKind: Int) {
    GENERAL("General", 10002),
    DM("DM", 10050),
    SEARCH("Search", 10007),
    BLOCKED("Blocked", 10006),
    LOCAL("Local", 0)
}

@Serializable
data class RelayConfig(
    val url: String,
    val read: Boolean = true,
    val write: Boolean = true,
    val auth: Boolean = true
) {
    companion object {
        val DEFAULTS = listOf(
            RelayConfig("wss://relay.damus.io", read = true, write = true),
            RelayConfig("wss://relay.primal.net", read = true, write = true),
            RelayConfig("wss://indexer.coracle.social", read = true, write = false),
            RelayConfig("wss://relay.nos.social", read = true, write = false)
        )

/** Fallback indexer relays used when the user hasn't configured search relays (kind 10007). */
        val DEFAULT_INDEXER_RELAYS = listOf(
            "wss://indexer.coracle.social",
            "wss://relay.nos.social",
            "wss://nos.lol",
            "wss://relay.damus.io",
            "wss://relay.primal.net"
        )

        private val IP_HOST_REGEX = Regex("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$")

        /**
         * Structural URL validation — can this URL be stored in a relay list?
         * Rejects: non-wss schemes, localhost, IP addresses, URLs with ports.
         */
        fun isValidUrl(url: String): Boolean {
            if (!url.startsWith("wss://")) return false
            val afterScheme = url.removePrefix("wss://")
            val hostPort = afterScheme.split("/", limit = 2)[0]
            if (":" in hostPort) return false // has a port
            val host = hostPort.lowercase()
            if (host == "localhost" || host.endsWith(".localhost")) return false
            if (IP_HOST_REGEX.matches(host)) return false
            return true
        }

        /** Why [isValidUrl] rejects an address, so the user can be told. */
        enum class Rejection { NOT_WSS, HAS_PORT, PRIVATE_HOST }

        /** Null when [isValidUrl] accepts [url], otherwise the reason it doesn't. */
        fun rejection(url: String): Rejection? {
            if (isValidUrl(url)) return null
            if (!url.startsWith("wss://")) return Rejection.NOT_WSS
            val hostPort = url.removePrefix("wss://").split("/", limit = 2)[0]
            return if (":" in hostPort) Rejection.HAS_PORT else Rejection.PRIVATE_HOST
        }

        /**
         * What someone typed as a relay address, tidied: trimmed, without a trailing slash, with
         * `wss://` added when there's no scheme, and with the scheme and host in lower case.
         */
        fun normalizeInput(input: String): String {
            val t = input.trim().trimEnd('/')
            if (t.isEmpty()) return t
            val withScheme = if ("://" in t) t else "wss://$t"
            val scheme = withScheme.substringBefore("://").lowercase()
            val rest = withScheme.substringAfter("://")
            val host = rest.substringBefore('/')
            val path = rest.substring(host.length)
            return "$scheme://${host.lowercase()}$path"
        }

        private val LOCAL_HOST_REGEX = Regex(
            "^ws://(" +
                "localhost|" +
                "127\\.0\\.0\\.1|" +
                "10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}|" +
                "192\\.168\\.\\d{1,3}\\.\\d{1,3}|" +
                "172\\.(1[6-9]|2\\d|3[01])\\.\\d{1,3}\\.\\d{1,3}|" +
                "[\\w.-]+:\\d+" +    // any host with explicit port
            ")(:\\d+)?(/.*)?$"
        )

        /** Returns true if the URL is a local/private relay (ws:// with localhost, loopback, or private IP). */
        fun isLocalRelayUrl(url: String): Boolean = LOCAL_HOST_REGEX.matches(url)
    }
}
