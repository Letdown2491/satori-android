package io.github.letdown2491.satori.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedContentFilterTest {
    @Test fun `swiping forward visits every type and comes back to All`() {
        val visited = generateSequence(FeedContentFilter.ALL) { it.neighbor(1) }
            .take(FeedContentFilter.entries.size + 1).toList()
        assertEquals(FeedContentFilter.entries + FeedContentFilter.ALL, visited)
    }

    @Test fun `swiping back stops at All, which leaves the side menu its swipe`() {
        assertEquals(FeedContentFilter.ALL, FeedContentFilter.NOTES_ONLY.neighbor(-1))
        assertNull(FeedContentFilter.ALL.neighbor(-1))
    }
}
