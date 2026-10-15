package com.nicetide.tides.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Large-screen content caps — card-column screens center at this width on
 *  tablets/folds instead of stretching edge-to-edge. Screens narrower than
 *  the cap measure identically, so phone layouts are untouched. */
val CONTENT_MAX_W = 840.dp

/** Cap for the bottom nav pill — full-width on phones, centered on wide
 *  screens so the bar doesn't span an entire tablet. */
val NAV_MAX_W = 640.dp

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

/** Per-screen state for the arrange-mode module drag: which module is
 *  held, its list offset at grab time, accumulated finger delta, and its
 *  measured height. One instance per screen; the graphicsLayer on each
 *  item reads it to keep the held module under the finger. */
class CardDragState {
    var key by mutableStateOf<String?>(null)
    var start by mutableFloatStateOf(0f)
    var accum by mutableFloatStateOf(0f)
    var size by mutableIntStateOf(0)
}

/**
 * Arrange-mode chrome for one module item: a long-press-drag overlay that
 * reorders [order] live (plain swipes keep scrolling the page, iOS-style)
 * plus the minus badge that hides the module. The overlay also stops a
 * card's inner gestures (map pan, row clicks) from swallowing the drag —
 * set [overlay] = false for modules whose own children must stay
 * touchable (the conditions card's stat tiles arrange themselves).
 */
@Composable
fun BoxScope.ModuleEditChrome(
    moduleKey: String,
    listState: LazyListState,
    order: List<String>,
    onOrderChange: (List<String>) -> Unit,
    onHide: () -> Unit,
    drag: CardDragState,
    haptics: HapticFeedback,
    overlay: Boolean = true,
    excludeKeys: Set<String> = setOf("hidden", "attrib"),
) {
    if (overlay) Box(Modifier.matchParentSize().pointerInput(moduleKey) {
        detectDragGesturesAfterLongPress(
            onDragStart = {
                val info = listState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.key == moduleKey }
                    ?: return@detectDragGesturesAfterLongPress
                drag.key = moduleKey
                drag.size = info.size
                drag.start = info.offset.toFloat()
                drag.accum = 0f
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            },
            onDrag = { change, d ->
                if (drag.key != moduleKey)
                    return@detectDragGesturesAfterLongPress
                change.consume()
                drag.accum += d.y
                val center = drag.start + drag.accum + drag.size / 2f
                val cur = order.indexOf(moduleKey)
                val target = listState.layoutInfo.visibleItemsInfo
                    .filter { it.key is String && it.key != moduleKey &&
                        it.key !in excludeKeys }
                    .minByOrNull { abs(it.offset + it.size / 2f - center) }
                if (target != null && cur >= 0) {
                    val tgt = order.indexOf(target.key as String)
                    val tMid = target.offset + target.size / 2f
                    if (tgt >= 0 && tgt != cur &&
                        ((tgt > cur && center > tMid) ||
                         (tgt < cur && center < tMid))) {
                        val nl = order.toMutableList()
                        nl.removeAt(cur)
                        nl.add(tgt, moduleKey)
                        onOrderChange(nl)
                        haptics.performHapticFeedback(
                            HapticFeedbackType.TextHandleMove)
                    }
                }
            },
            onDragEnd = { drag.key = null },
            onDragCancel = { drag.key = null },
        )
    })
    ModuleMinusBadge(
        onRemove = {
            onHide()
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        },
        modifier = Modifier.align(Alignment.TopStart)
            .offset((-7).dp, (-7).dp))
}

/** While a module is held near a viewport edge, keep the page scrolling —
 *  drag callbacks stop when the finger parks, so auto-scroll runs on a
 *  frame tick of its own for as long as [drag] holds a key. */
@Composable
fun CardDragEdgeScroll(listState: LazyListState, drag: CardDragState) {
    LaunchedEffect(drag.key) {
        if (drag.key == null) return@LaunchedEffect
        while (true) {
            val vp = listState.layoutInfo
            val center = drag.start + drag.accum + drag.size / 2f
            if (center > vp.viewportEndOffset - 160f)
                listState.scroll { scrollBy(30f) }
            else if (center < vp.viewportStartOffset + 160f)
                listState.scroll { scrollBy(-30f) }
            kotlinx.coroutines.delay(16)
        }
    }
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
