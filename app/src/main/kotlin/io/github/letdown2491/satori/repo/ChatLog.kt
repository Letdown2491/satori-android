package io.github.letdown2491.satori.repo

/**
 * Chat messages kept oldest first, at most a set number of them (#41). A new message goes in its
 * place by time instead of sorting the whole chat again, and past the limit the oldest go.
 */
internal object ChatLog {
    /** The most messages kept in memory for one live stream or group. */
    const val MAX_MESSAGES = 500

    /**
     * Puts [item] in [list] by [timeOf], after any with the same time, and drops the oldest past
     * [max]. Returns the messages dropped, which is [item] itself when it's older than all of a
     * full chat, and then it isn't added.
     */
    fun <T> insert(list: MutableList<T>, item: T, max: Int = MAX_MESSAGES, timeOf: (T) -> Long): List<T> {
        val time = timeOf(item)
        if (list.size >= max && list.isNotEmpty() && time < timeOf(list[0])) return listOf(item)
        var lo = 0
        var hi = list.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (timeOf(list[mid]) <= time) lo = mid + 1 else hi = mid
        }
        list.add(lo, item)
        if (list.size <= max) return emptyList()
        val extra = list.subList(0, list.size - max)
        val dropped = extra.toList()
        extra.clear()
        return dropped
    }
}
