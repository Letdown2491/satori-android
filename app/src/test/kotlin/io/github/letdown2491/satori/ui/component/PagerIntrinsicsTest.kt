package io.github.letdown2491.satori.ui.component

import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class PagerIntrinsicsTest {
    private val scope = object : IntrinsicMeasureScope {
        override val density = 2f
        override val fontScale = 1f
        override val layoutDirection = LayoutDirection.Ltr
    }

    /** Throws if measured early, as a pager does. */
    private val pager = object : IntrinsicMeasurable {
        override val parentData: Any? = null
        override fun minIntrinsicWidth(height: Int): Int = error("Pagers can't be measured early")
        override fun maxIntrinsicWidth(height: Int): Int = error("Pagers can't be measured early")
        override fun minIntrinsicHeight(width: Int): Int = error("Pagers can't be measured early")
        override fun maxIntrinsicHeight(width: Int): Int = error("Pagers can't be measured early")
    }

    private val modifier = PagerIntrinsics { width -> width / 2 }

    @Test
    fun `the size is known without measuring the pager`() = with(modifier) {
        assertEquals(0, scope.minIntrinsicWidth(pager, Constraints.Infinity))
        assertEquals(640, scope.maxIntrinsicWidth(pager, Constraints.Infinity))
        assertEquals(300, scope.minIntrinsicHeight(pager, 600))
        assertEquals(300, scope.maxIntrinsicHeight(pager, 600))
    }

    @Test
    fun `the preferred width is used when the width is unlimited`() = with(modifier) {
        assertEquals(320, scope.maxIntrinsicHeight(pager, Constraints.Infinity))
    }

    @Test
    fun `the height is never negative`() = with(PagerIntrinsics { width -> width - 100 }) {
        assertEquals(0, scope.maxIntrinsicHeight(pager, 20))
    }
}
