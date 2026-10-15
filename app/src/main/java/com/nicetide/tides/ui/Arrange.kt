package com.nicetide.tides.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Edit-mode ("jiggle mode") machinery shared by the Forecast tab's module
 * cards and the conditions stat tiles — long-press anything to enter, drag
 * to reorder, minus badge to hide, hidden shelf to re-add, Done to leave.
 * Honors the app's reduced-motion promise: jiggle stays off when the system
 * animator scale is zeroed.
 */

/** Merge a stored module order with the live key set — stored keys keep
 *  their slots, dropped keys disappear, new modules append in default order. */
fun applyModuleOrder(all: List<String>, saved: List<String>): List<String> {
    if (saved.isEmpty()) return all
    val seen = LinkedHashSet<String>()
    val out = mutableListOf<String>()
    for (k in saved) if (k in all && seen.add(k)) out += k
    for (k in all) if (seen.add(k)) out += k
    return out
}

/** iOS-style jiggle — a small rotation oscillation with a phase offset per
 *  module so the surface doesn't swing in lockstep. */
fun Modifier.jiggle(enabled: Boolean, seed: Int = 0): Modifier = composed {
    if (!enabled || !ambientMotionEnabled()) return@composed this
    val t = rememberInfiniteTransition(label = "jiggle")
    val period = 120 + (abs(seed) % 4) * 24
    val rot by t.animateFloat(-1.1f, 1.1f,
        infiniteRepeatable(tween(period, easing = LinearEasing),
            RepeatMode.Reverse),
        label = "jiggleRot")
    val drift by t.animateFloat(-0.5f, 0.5f,
        infiniteRepeatable(tween(period * 2 + 40, easing = LinearEasing),
            RepeatMode.Reverse),
        label = "jiggleDrift")
    graphicsLayer { rotationZ = rot; translationX = drift }
}

/** Corner badge shown on each module while editing — iOS minus circle. */
@Composable
fun ModuleMinusBadge(onRemove: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 6.dp,
        modifier = modifier.size(26.dp)
            .clickable(onClick = onRemove),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Remove, "Hide module",
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp))
        }
    }
}

/** The "hidden shelf" — chips listing removed modules, tap to restore. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HiddenModulesRow(
    title: String,
    hidden: List<Pair<String, String>>,
    onRestore: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (hidden.isEmpty()) return
    Column(modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            modifier = Modifier.padding(bottom = 6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            hidden.forEach { (key, label) ->
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant
                        .copy(alpha = 0.5f),
                    modifier = Modifier.clickable { onRestore(key) },
                ) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        androidx.compose.foundation.layout.Row(
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Add, "Show $label",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp))
                            Text("  $label",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                                    .copy(alpha = 0.85f))
                        }
                    }
                }
            }
        }
    }
}
