package io.github.letdown2491.satori.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.letdown2491.satori.R

/** A colored dot next to a label. The label keeps the normal text color, so it's always readable. */
@Composable
fun DotLabel(text: String, dotColor: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(Modifier.size(6.dp).background(dotColor, CircleShape))
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** The shared design's live green, the same in every theme and in Satori for desktop. */
val LiveColor = Color(0xFF4CAF6A)

@Composable
fun LiveBadge(modifier: Modifier = Modifier) {
    DotLabel(stringResource(R.string.live_badge), LiveColor, modifier)
}
