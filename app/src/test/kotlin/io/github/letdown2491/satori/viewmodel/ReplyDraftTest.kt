package io.github.letdown2491.satori.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Test

class ReplyDraftTest {
    @Test fun `only what was sent is taken out of the box`() {
        assertEquals("", ReplyDraft.withoutSent(" hello ", "hello"))
        assertEquals("and more", ReplyDraft.withoutSent("hello and more", "hello"))
        assertEquals("changed", ReplyDraft.withoutSent("changed", "hello"))
    }
}
