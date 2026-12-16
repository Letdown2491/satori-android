package io.github.letdown2491.satori.ui.component

import androidx.compose.runtime.compositionLocalOf
import kotlin.math.roundToInt

/**
 * The most a feed shows of a tall picture (#71): a 3:4 portrait, the same rule as desktop's
 * (D175). A taller picture is cut there, showing its top with a fade and a line saying how much
 * is hidden. The opened post's thread, articles and the full-screen view show all of it.
 */
object TallImage {
    /** Width over height of the tallest box a feed gives a picture. */
    const val LIMIT = 3f / 4f

    /**
     * The thinnest shape any picture box gets, 1:20, even shown whole: a post's tags could
     * otherwise ask for a box too tall to lay out.
     */
    const val MIN_RATIO = 1f / 20f

    /** Whether a picture of this shape (width over height) is cut. */
    fun isCut(ratio: Float, whole: Boolean): Boolean = !whole && ratio > 0f && ratio < LIMIT

    /** The shape of the box it gets. */
    fun boxRatio(ratio: Float, whole: Boolean): Float = if (isCut(ratio, whole)) LIMIT else ratio.coerceAtLeast(MIN_RATIO)

    /** How much of a cut picture is hidden, in percent, as desktop rounds it. */
    fun hiddenPercent(ratio: Float): Int = ((1f - ratio / LIMIT) * 100f).roundToInt()
}

/** True where pictures show whole: the opened post's thread and articles. */
val LocalWholeMedia = compositionLocalOf { false }
