package io.github.letdown2491.satori.repo

import io.github.letdown2491.satori.viewmodel.FeedContentFilter
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedGapsTest {
    private val articles = setOf(30023)

    private data class Item(val time: Long, val loadedBy: Set<Int>? = null)

    private fun show(filter: Set<Int>?, vararg items: Item) =
        withoutGaps(items.toList(), filter, { it.time }, { it.loadedBy }).map { it.time }

    @Test fun `old articles don't make the main feed skip posts`() {
        val items = arrayOf(Item(100), Item(95, articles), Item(90), Item(10, articles))
        assertEquals(listOf(100L, 95L, 90L), show(null, *items))
    }

    @Test fun `old articles appear once the main feed reaches them`() {
        assertEquals(listOf(100L, 10L, 5L), show(null, Item(100), Item(10, articles), Item(5)))
    }

    @Test fun `the articles filter shows everything it loaded`() {
        assertEquals(listOf(100L, 10L), show(articles, Item(100), Item(10, articles)))
        assertEquals(listOf(10L), show(articles, Item(10, articles)))
    }

    @Test fun `nothing shows until this filter has loaded something`() {
        assertEquals(emptyList<Long>(), show(null, Item(10, articles)))
    }

    @Test fun `late posts belong to the filter that asked for them`() {
        for (filter in FeedContentFilter.entries) {
            assertEquals(filter, FeedContentFilter.fromLoadSubId(filter.loadSubId))
        }
        assertEquals(null, FeedContentFilter.fromLoadSubId("relay-loadmore"))
    }
}
