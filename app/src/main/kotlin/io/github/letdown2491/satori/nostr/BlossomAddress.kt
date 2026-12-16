package io.github.letdown2491.satori.nostr

import java.net.URI

/**
 * Blossom addresses in ordinary links (NIP-B7, #82): a link whose last path segment is a file's
 * SHA-256, with or without an extension, names the same file on any Blossom server. The same rule
 * as desktop's (`blossom_target`, `blossom_alternates`).
 */
object BlossomAddress {
    /** The most servers one picture is looked for on: the list is its author's to write. */
    const val MAX_ALTERNATES = 5

    private val EXTENSION = Regex("^\\.[A-Za-z0-9]+$")

    /** The hash, lowercase, and the extension with its dot, lowercase or empty. */
    fun target(url: String): Pair<String, String>? {
        val path = runCatching { URI(url) }.getOrNull()?.takeIf { it.scheme != null }?.rawPath ?: return null
        val segment = path.substringAfterLast('/')
        val dot = segment.indexOf('.')
        val hash = if (dot >= 0) segment.substring(0, dot) else segment
        val ext = if (dot >= 0) segment.substring(dot) else ""
        if (hash.length != 64 || !hash.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        if (ext.isNotEmpty() && !EXTENSION.matches(ext)) return null
        return hash.lowercase() to ext.lowercase()
    }

    /**
     * The same file on [servers], in their order: `server/<hash><ext>` for each https server,
     * leaving out [url] itself and repeats, at most [MAX_ALTERNATES].
     */
    fun alternates(url: String, servers: List<String>): List<String> {
        val (hash, ext) = target(url) ?: return emptyList()
        val out = LinkedHashSet<String>()
        for (server in servers) {
            val base = server.trim().trimEnd('/')
            val host = runCatching { URI(base) }.getOrNull()?.takeIf { it.scheme.equals("https", true) && it.userInfo == null }?.host
            if (host.isNullOrEmpty()) continue
            val alt = "$base/$hash$ext"
            if (alt != url) out += alt
            if (out.size == MAX_ALTERNATES) break
        }
        return out.toList()
    }
}
