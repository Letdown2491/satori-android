package io.github.letdown2491.satori.nostr

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.URLDecoder

/**
 * A saved connection to a remote signer (bunker). [clientKey] is a private key made only for this
 * connection. It isn't the user's key, but it can ask the signer to sign, so keep it encrypted.
 */
@Serializable
data class BunkerConnection(
    val signerPubkey: String,
    val relays: List<String>,
    val clientKey: String
) {
    override fun toString() = "BunkerConnection(signerPubkey=$signerPubkey, relays=$relays)"
}

/** Remote signing messages. Connections are handled by [BunkerClient]. */
object Nip46 {
    const val KIND = 24133
    private const val MAX_RELAYS = 10
    private val json = Json { ignoreUnknownKeys = true }
    private val PUBKEY = Regex("[0-9a-f]{64}")

    /** [secret] works for one connection only, so it's never saved. */
    class BunkerUri(val signerPubkey: String, val relays: List<String>, val secret: String?)

    class Reply(val id: String, val result: String?, val error: String?) {
        /** The page where the user can approve the request. The real reply comes later. */
        val approvalUrl: String? get() = error?.takeIf { result == "auth_url" }
    }

    fun isBunkerUri(text: String) = text.trim().startsWith("bunker://", ignoreCase = true)

    fun isPubkey(text: String) = PUBKEY.matches(text)

    /** Returns null if the link has no valid public key or no relay that can be used. */
    fun parseUri(text: String): BunkerUri? {
        if (!isBunkerUri(text)) return null
        val rest = text.trim().drop("bunker://".length)
        val pubkey = rest.substringBefore('?').trimEnd('/').lowercase()
        if (!isPubkey(pubkey)) return null
        val params = rest.substringAfter('?', "").split('&').mapNotNull { param ->
            val value = param.substringAfter('=', "")
            try {
                // "+" is only a space in web forms
                param.substringBefore('=') to URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        val relays = usableRelays(params.filter { it.first == "relay" }.map { it.second })
        if (relays.isEmpty()) return null
        val secret = params.firstOrNull { it.first == "secret" }?.second?.ifEmpty { null }
        return BunkerUri(pubkey, relays, secret)
    }

    fun usableRelays(urls: List<String>): List<String> =
        urls.map { it.trim().trimEnd('/') }.filter(::isUsableRelay).distinct().take(MAX_RELAYS)

    private fun isUsableRelay(url: String): Boolean {
        val uri = try { URI(url) } catch (_: Exception) { return false }
        val host = uri.host?.lowercase() ?: return false
        return when (uri.scheme?.lowercase()) {
            "wss" -> true
            // Without TLS, only use private networks or Tor, which encrypts .onion traffic
            "ws" -> isPrivateHost(host) || host.endsWith(".onion")
            else -> false
        }
    }

    /** True for this phone, home networks and VPNs. Tor can't reach these. */
    fun isPrivateHost(host: String): Boolean {
        if (host == "localhost") return true
        val parts = host.split('.').map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return false }
        if (parts.size != 4) return false
        val (a, b) = parts
        return a == 127 || a == 10 || (a == 192 && b == 168) ||
            (a == 172 && b in 16..31) || (a == 100 && b in 64..127)
    }

    fun request(id: String, method: String, params: List<String>): String = buildJsonObject {
        put("id", JsonPrimitive(id))
        put("method", JsonPrimitive(method))
        put("params", JsonArray(params.map(::JsonPrimitive)))
    }.toString()

    /** Always sends all four values, because their order matters. */
    fun connectParams(uri: BunkerUri): List<String> =
        listOf(uri.signerPubkey, uri.secret.orEmpty(), permissions(), clientMetadata())

    /** Lets the signer show which app is asking. */
    private fun clientMetadata(): String = buildJsonObject {
        put("name", JsonPrimitive("Satori"))
        put("url", JsonPrimitive("https://github.com/Letdown2491/satori-android"))
        put(
            "image",
            JsonPrimitive(
                "https://raw.githubusercontent.com/Letdown2491/satori-android/main/" +
                    "app/src/main/res/mipmap-xxhdpi/ic_launcher.png"
            )
        )
    }.toString()

    private fun permissions(): String =
        (SIGNER_KINDS.map { "sign_event:$it" } + SIGNER_METHODS).joinToString(",")

    fun eventToSign(event: NostrEvent): String = buildJsonObject {
        put("kind", JsonPrimitive(event.kind))
        put("content", JsonPrimitive(event.content))
        put("tags", buildJsonArray { event.tags.forEach { add(JsonArray(it.map(::JsonPrimitive))) } })
        put("created_at", JsonPrimitive(event.created_at))
    }.toString()

    fun parseReply(text: String): Reply? = try {
        val reply = json.parseToJsonElement(text).jsonObject
        Reply(
            id = reply.getValue("id").jsonPrimitive.content,
            result = reply["result"].asText(),
            error = reply["error"].asText()?.ifEmpty { null }
        )
    } catch (_: Exception) {
        null
    }

    /** Returns null if the signer isn't changing its relays. */
    fun parseRelays(result: String?): List<String>? = try {
        val urls = (json.parseToJsonElement(result.orEmpty()) as? JsonArray)?.map { it.jsonPrimitive.content }
        urls?.let(::usableRelays)?.ifEmpty { null }
    } catch (_: Exception) {
        null
    }

    private fun JsonElement?.asText(): String? = when (this) {
        null, JsonNull -> null
        is JsonPrimitive -> contentOrNull
        else -> toString()
    }
}
