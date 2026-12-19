package io.github.letdown2491.satori.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

private val FLING_SPEED = 400.dp

/**
 * Swiping sideways moves to the next tab (1) or the previous one (-1). The content follows the
 * finger, and letting go early puts it back.
 *
 * Content that scrolls sideways itself, such as a picture gallery, gets the swipe first. A swipe
 * [canStep] turns down is left for the screen around this, so the side menu can still open.
 */
@Composable
fun Modifier.swipeBetween(canStep: (Int) -> Boolean, onStep: (Int) -> Unit): Modifier {
    val can by rememberUpdatedState(canStep)
    val step by rememberUpdatedState(onStep)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }

    return clipToBounds()
        .pointerInput(rtl) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var dragged = 0f
                val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                    val moved = change.position - down.position
                    // Mostly sideways, so a slanted scroll stays a scroll.
                    if (abs(moved.x) > abs(moved.y) * 1.5f && can(stepFor(over, rtl))) {
                        change.consume()
                        dragged = over
                    }
                } ?: return@awaitEachGesture

                val side = sign(dragged)
                val velocity = VelocityTracker()
                val finished = horizontalDrag(start.id) { change ->
                    velocity.addPosition(change.uptimeMillis, change.position)
                    dragged += change.positionChange().x
                    change.consume()
                    // Never past the start, which would uncover the other side.
                    val shown = if (sign(dragged) == side) dragged else 0f
                    scope.launch { offset.snapTo(shown) }
                }
                val width = size.width.toFloat()
                val go = finished && swipeCounts(
                    dragged * side, velocity.calculateVelocity().x * side, width, FLING_SPEED.toPx()
                )
                scope.launch {
                    if (go) {
                        offset.animateTo(side * width, tween(120))
                        step(stepFor(side, rtl))
                        offset.snapTo(-side * width)
                    }
                    offset.animateTo(0f, tween(180))
                }
            }
        }
        .graphicsLayer { translationX = offset.value }
}

/** Dragging left goes to the next tab, or to the previous one in a right-to-left layout. */
internal fun stepFor(drag: Float, rtl: Boolean): Int = if ((drag < 0) != rtl) 1 else -1

/** Whether a swipe went far or fast enough. Both are measured in the direction it started in. */
internal fun swipeCounts(dragged: Float, velocity: Float, width: Float, flingSpeed: Float): Boolean =
    dragged > 0 && velocity > -flingSpeed && (dragged > width * 0.3f || velocity > flingSpeed)
