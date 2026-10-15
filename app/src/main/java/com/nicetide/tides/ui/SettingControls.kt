package com.nicetide.tides.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.nicetide.tides.ui.theme.TideRadius

/**
 * iOS-class segmented control: equal-weight segments inside a glass
 * container with a selection pill that springs between positions. Used
 * wherever a small set of mutually exclusive options needs to feel tactile.
 */
@Composable
fun SegControl(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (options.isEmpty()) return
    val selIdx = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    Surface(
        color = glassColor(),
        border = glassBorder(),
        shape = RoundedCornerShape(TideRadius.M),
        modifier = modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(3.dp)) {
            val segW = maxWidth / options.size
            val pillX by animateDpAsState(
                segW * selIdx,
                motionSpec(spring(Spring.DampingRatioNoBouncy,
                    Spring.StiffnessMediumLow)),
                label = "segPill")
            Box(
                Modifier
                    .offset { IntOffset(pillX.roundToPx(), 0) }
                    .width(segW)
                    .height(46.dp)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        RoundedCornerShape(14.dp)),
            )
            Row(Modifier.fillMaxWidth()) {
                for ((v, label) in options) {
                    val sel = v == selected
                    val labelColor by animateColorAsState(
                        if (sel) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                        motionSpec(tween(TideMotion.SNAPPY)), label = "segLabel")
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        color = labelColor,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .selectable(sel, role = Role.Tab) { onSelect(v) }
                            .height(46.dp)
                            .wrapContentHeight(Alignment.CenterVertically),
                    )
                }
            }
        }
    }
}



/**
 * Choice pills that wrap to a second row when labels are long, so text is
 * never clipped against a chip edge. Used by Settings and widget config.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoicePills(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for ((value, label) in options) {
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(label, modifier = Modifier.padding(horizontal = 4.dp)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }
    }
}

/** Toggle chip for multi-select layer sets — weather overlays, chart lanes. */
@Composable
fun LayerChip(label: String, on: Boolean, onClick: () -> Unit) {
    val container by animateColorAsState(
        if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
            else glassColor(),
        motionSpec(tween(TideMotion.SNAPPY)), label = "chipBg")
    val labelColor by animateColorAsState(
        if (on) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
        motionSpec(tween(TideMotion.SNAPPY)), label = "chipLabel")
    Surface(
        color = container,
        border = glassBorder(),
        shape = RoundedCornerShape(14.dp),
        onClick = onClick,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = labelColor,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}
