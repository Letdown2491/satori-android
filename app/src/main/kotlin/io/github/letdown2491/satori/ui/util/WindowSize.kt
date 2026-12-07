package io.github.letdown2491.satori.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo

/** The app window's width in dp, which follows split screen and resizing. */
@Composable
fun windowWidthDp(): Int = with(LocalDensity.current) {
    LocalWindowInfo.current.containerSize.width.toDp().value.toInt()
}

/** The app window's height in dp, which follows split screen and resizing. */
@Composable
fun windowHeightDp(): Int = with(LocalDensity.current) {
    LocalWindowInfo.current.containerSize.height.toDp().value.toInt()
}
