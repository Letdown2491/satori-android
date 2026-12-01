package io.github.letdown2491.satori.nostr

object Nip02 {
    data class FollowEntry(
        val pubkey: String,
        val relayHint: String? = null,
        val petname: String? = null
    )

    fun parseFollowList(event: NostrEvent): List<FollowEntry> {
        if (event.kind != 3) return emptyList()
        return event.tags.mapNotNull { tag ->
            if (tag.size < 2 || tag[0] != "p") return@mapNotNull null
            FollowEntry(
                pubkey = tag[1],
                relayHint = tag.getOrNull(2)?.ifBlank { null },
                petname = tag.getOrNull(3)?.ifBlank { null }
            )
        }
    }

}
