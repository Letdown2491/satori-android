package io.github.letdown2491.satori.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

class SegmentedTab(val label: String, val icon: Painter)

/** A row of two or three choices, one of them selected. */
@Composable
fun SegmentedTabs(tabs: List<SegmentedTab>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = colors.surfaceVariant) {
        Row(modifier = Modifier.padding(4.dp).selectableGroup()) {
            tabs.forEachIndexed { index, tab ->
                val isSelected = index == selected
                val shape = RoundedCornerShape(8.dp)
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(shape)
                        .selectable(isSelected, role = Role.Tab, onClick = { onSelect(index) }),
                    shape = shape,
                    color = if (isSelected) colors.surface else Color.Transparent,
                    border = if (isSelected) BorderStroke(1.dp, colors.outline) else null
                ) {
                    Row(
                        modifier = Modifier.heightIn(min = 44.dp).padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val tint = if (isSelected) colors.onSurface else colors.onSurfaceVariant
                        // With large text the words need the room.
                        if (LocalDensity.current.fontScale <= 1.3f) {
                            Icon(tab.icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            tab.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                            color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
