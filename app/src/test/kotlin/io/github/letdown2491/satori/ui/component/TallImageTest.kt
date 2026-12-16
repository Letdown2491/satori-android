package io.github.letdown2491.satori.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TallImageTest {
    @Test
    fun aFeedCutsPicturesTallerThanAPortrait() {
        assertTrue(TallImage.isCut(9f / 16f, whole = false))
        assertFalse(TallImage.isCut(3f / 4f, whole = false))
        assertFalse(TallImage.isCut(16f / 9f, whole = false))
        assertEquals(TallImage.LIMIT, TallImage.boxRatio(1f / 3f, whole = false))
    }

    @Test
    fun theOpenedPostShowsThemWhole() {
        assertFalse(TallImage.isCut(1f / 3f, whole = true))
        assertEquals(1f / 3f, TallImage.boxRatio(1f / 3f, whole = true))
    }

    @Test
    fun itSaysHowMuchIsHiddenAsDesktopDoes() {
        // A 1:2 picture shows 2/3 of its height at 3:4 wide.
        assertEquals(33, TallImage.hiddenPercent(1f / 2f))
        assertEquals(58, TallImage.hiddenPercent(5f / 16f))
    }

    @Test
    fun anUnknownShapeIsNeverCut() {
        assertFalse(TallImage.isCut(0f, whole = false))
    }

    @Test
    fun noShapeAsksForABoxTooTallToLayOut() {
        assertEquals(TallImage.MIN_RATIO, TallImage.boxRatio(1f / 100_000f, whole = true))
        assertEquals(TallImage.LIMIT, TallImage.boxRatio(1f / 100_000f, whole = false))
    }
}
