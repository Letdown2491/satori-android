package io.github.letdown2491.satori.repo

/**
 * Loading older posts for one filter, such as Articles, can go back years. Showing those in
 * another filter would hide a gap, and "Load more" would skip every post in between. So a post
 * loaded by another filter only shows once this filter has loaded back to the same date.
 *
 * [events] is newest first. [loadedBy] is the filter that loaded a post, or null for the normal
 * feed. [filter] is the one being shown, or null for everything.
 */
internal fun <T> withoutGaps(
    events: List<T>,
    filter: Set<Int>?,
    time: (T) -> Long,
    loadedBy: (T) -> Set<Int>?
): List<T> {
    fun isOwn(event: T) = loadedBy(event).let { it == null || it == filter }
    val loadedBackTo = events.lastOrNull(::isOwn)?.let(time) ?: return emptyList()
    return events.filter { isOwn(it) || time(it) >= loadedBackTo }
}
