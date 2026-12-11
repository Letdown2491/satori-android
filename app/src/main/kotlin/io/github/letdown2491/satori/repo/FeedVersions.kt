package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.nostr.NostrEvent

/**
 * An author can edit an article, or any other addressable post (kinds 30000 to 39999): each
 * edit is a new event, with a new id, at the same address. A feed shows one version of each,
 * the newest, in the place the first one held, so an edit never moves what the reader sees
 * (#74, and satori-desktop#104). Photos and videos (kinds 20 to 22) aren't addressable, so a
 * shared d tag never replaces them.
 */
internal sealed interface Placement {
    /** Not a version of anything in the list: add it as a new post. */
    data object Add : Placement

    /** A newer version of the post at [index]: put it there instead. */
    data class Replace(val index: Int) : Placement

    /** An older version of a post already in the list: leave it out. */
    data object Older : Placement
}

/** Where [event] goes in [list], a feed that shows one version of each post. */
internal fun placeVersion(list: List<NostrEvent>, event: NostrEvent): Placement {
    if (event.kind !in ADDRESSABLE) return Placement.Add
    val d = dTag(event)
    val at = list.indexOfFirst {
        it.id != event.id && it.kind == event.kind && it.pubkey == event.pubkey && dTag(it) == d
    }
    if (at < 0) return Placement.Add
    return if (isNewerVersion(event, list[at])) Placement.Replace(at) else Placement.Older
}

/**
 * Puts [event] in [list] if it is a newer version of a post already there, and keeps [ids],
 * the set of ids in [list], in step. [onReplace] runs first, with the version being replaced,
 * so the caller can carry over what it keeps per post, such as the sort time. Returns where
 * the event went: on [Placement.Add] the caller still has to insert it, and on
 * [Placement.Older] nothing changed.
 */
internal fun replaceVersion(
    list: MutableList<NostrEvent>,
    ids: MutableSet<String>?,
    event: NostrEvent,
    onReplace: (old: NostrEvent) -> Unit = {},
): Placement {
    val place = placeVersion(list, event)
    if (place is Placement.Replace) {
        val old = list[place.index]
        onReplace(old)
        ids?.remove(old.id)
        ids?.add(event.id)
        list[place.index] = event
    }
    return place
}

/** NIP-01: the later version wins, and on a tie the one with the lower id. */
private fun isNewerVersion(new: NostrEvent, old: NostrEvent): Boolean =
    new.created_at > old.created_at || (new.created_at == old.created_at && new.id < old.id)

private fun dTag(event: NostrEvent): String =
    event.tags.firstOrNull { it.size >= 2 && it[0] == "d" }?.get(1) ?: ""

private val ADDRESSABLE = 30000..39999
