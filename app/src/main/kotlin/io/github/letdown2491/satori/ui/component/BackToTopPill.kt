package io.github.letdown2491.satori.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.letdown2491.satori.R
import kotlinx.coroutines.launch

/**
 * "Back to top" (#70, the shared design's D152): a pill at the top center that shows while the
 * reader scrolls up and isn't at the top. Tapping it jumps to the top and hides it. Threads,
 * articles and profiles use it; feeds go back to the top when Home is tapped again.
 * [topInset] moves it down, below anything pinned to the top of the list, such as a tab row.
 */
@Composable
fun BoxScope.BackToTopPill(listState: LazyListState, topInset: Dp = 0.dp) {
    val scope = rememberCoroutineScope()
    var shown by remember { mutableStateOf(false) }
    var previousIndex by remember { mutableIntStateOf(0) }
    var previousOffset by remember { mutableIntStateOf(0) }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            previousIndex = listState.firstVisibleItemIndex
            previousOffset = listState.firstVisibleItemScrollOffset
            snapshotFlow {
                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            }.collect { (index, offset) ->
                val scrolledUp = index < previousIndex || (index == previousIndex && offset < previousOffset)
                val notAtTop = index > 0 || offset > 0
                shown = scrolledUp && notAtTop
                previousIndex = index
                previousOffset = offset
            }
        }
    }

    AnimatedVisibility(
        visible = shown,
        enter = slideInVertically { -it },
        exit = slideOutVertically { -it },
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = topInset + 8.dp)
    ) {
        Surface(
            onClick = {
                scope.launch {
                    listState.scrollToItem(0)
                    shown = false
                }
            },
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.KeyboardArrowUp,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    stringResource(R.string.back_to_top),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}
