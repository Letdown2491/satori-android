package io.github.letdown2491.satori.nostr

import io.github.letdown2491.satori.repo.CurrentRevision
import io.github.letdown2491.satori.repo.NewContent
import io.github.letdown2491.satori.repo.Replacement

/** Changes to single entries that leave every other public and private tag as it was. */
object TagEdits {
    private fun List<String>.matches(name: String, values: Set<String>) =
        size >= 2 && this[0] == name && this[1] in values

    fun eventTag(id: String, hints: Map<String, String>): List<String> = listOfNotNull("e", id, hints[id])

    /** Screens show URLs without surrounding spaces or a final slash, but they may be published with them. */
    private fun comparable(tag: List<String>): List<String> =
        if (tag.size >= 2 && tag[0] in URL_TAGS) tag.toMutableList().also { it[1] = it[1].trim().trimEnd('/') }
        else tag

    private fun startsWith(tag: List<String>, prefix: List<String>): Boolean =
        comparable(tag).take(prefix.size) == comparable(prefix)

    private val URL_TAGS = setOf("r", "relay", "server")

    /** Sets one public tag's value, keeping its position and everything else. */
    fun setPublic(current: CurrentRevision, name: String, value: String): Replacement {
        val index = current.tags.indexOfFirst { it.firstOrNull() == name }
        val tag = listOf(name, value)
        return Replacement(
            if (index < 0) current.tags + listOf(tag)
            else current.tags.mapIndexed { i, old -> if (i == index) tag else old }
        )
    }

    /**
     * Applies the difference between what the user was shown and what they chose. Published
     * entries the user never saw are kept, and entries they didn't add are never published.
     */
    fun applyChanges(
        current: CurrentRevision,
        shown: List<List<String>>,
        chosen: List<List<String>>
    ): Replacement? {
        val removed = shown - chosen.toSet()
        val kept = current.tags.filterNot { tag -> removed.any { startsWith(tag, it) } }
        val added = (chosen - shown.toSet()).filter { tag -> kept.none { startsWith(it, tag) } }
        val result = kept + added
        return if (result == current.tags) null else Replacement(result)
    }

    /** Like [applyChanges], and also applies the chosen order to the entries it includes. */
    fun applyOrderedChanges(
        current: CurrentRevision,
        shown: List<List<String>>,
        chosen: List<List<String>>
    ): Replacement? {
        val changed = applyChanges(current, shown, chosen)?.tags ?: current.tags
        val reordered = shown.filter { it in chosen } != chosen.filter { it in shown }
        if (!reordered) return if (changed == current.tags) null else Replacement(changed)
        fun rank(tag: List<String>) = chosen.indexOfFirst { startsWith(tag, it) }
        val ordered = changed.filter { rank(it) >= 0 }.sortedBy(::rank).iterator()
        val result = changed.map { if (rank(it) >= 0) ordered.next() else it }
        return if (result == current.tags) null else Replacement(result)
    }

    private fun missing(existing: List<List<String>>, wanted: List<List<String>>) =
        wanted.filter { tag -> existing.none { it.matches(tag[0], setOf(tag[1])) } }

    fun addPublic(current: CurrentRevision, wanted: List<List<String>>): Replacement? {
        val new = missing(current.tags, wanted)
        return if (new.isEmpty()) null else Replacement(current.tags + new)
    }

    suspend fun addPrivate(current: CurrentRevision, wanted: List<List<String>>): Replacement? {
        val existing = current.privateTags()
        val new = missing(current.tags + existing, wanted)
        return if (new.isEmpty()) null else Replacement(current.tags, NewContent.Private(existing + new))
    }

    /** Adds to the encrypted part when the list has one, so private entries never become public. */
    suspend fun add(current: CurrentRevision, wanted: List<List<String>>): Replacement? =
        if (current.event?.content.isNullOrBlank()) addPublic(current, wanted) else addPrivate(current, wanted)

    /** Removes matching entries from both parts of the list. */
    suspend fun remove(current: CurrentRevision, name: String, values: Set<String>): Replacement? =
        removeWhere(current) { it.matches(name, values) }

    suspend fun removeWhere(current: CurrentRevision, matches: (List<String>) -> Boolean): Replacement? {
        val public = current.tags.filterNot(matches)
        val private = current.privateTags()
        val keptPrivate = private.filterNot(matches)
        return when {
            keptPrivate.size != private.size -> Replacement(public, NewContent.Private(keptPrivate))
            public.size != current.tags.size -> Replacement(public)
            else -> null
        }
    }

    /** For kinds whose content isn't an encrypted tag list, such as kind 3. */
    fun removePublic(current: CurrentRevision, name: String, values: Set<String>): Replacement? {
        val kept = current.tags.filterNot { it.matches(name, values) }
        return if (kept.size == current.tags.size) null else Replacement(kept)
    }
}
