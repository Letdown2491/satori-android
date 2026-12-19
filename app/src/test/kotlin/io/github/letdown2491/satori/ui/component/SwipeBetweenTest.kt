package io.github.letdown2491.satori.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeBetweenTest {
    private fun counts(dragged: Float, velocity: Float) = swipeCounts(dragged, velocity, 1000f, 400f)

    @Test fun `dragging left goes to the next tab, mirrored in right-to-left`() {
        assertEquals(1, stepFor(-10f, rtl = false))
        assertEquals(-1, stepFor(10f, rtl = false))
        assertEquals(-1, stepFor(-10f, rtl = true))
        assertEquals(1, stepFor(10f, rtl = true))
    }

    @Test fun `a long drag or a fling counts, a short slow one doesn't`() {
        assertTrue(counts(350f, 0f))
        assertTrue(counts(50f, 500f))
        assertFalse(counts(200f, 100f))
    }

    @Test fun `flinging back cancels, however far it went`() {
        assertFalse(counts(600f, -500f))
        assertFalse(counts(-20f, 500f))
    }
}
