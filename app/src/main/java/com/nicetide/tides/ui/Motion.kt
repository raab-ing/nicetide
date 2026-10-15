package com.nicetide.tides.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/**
 * Shared motion language — timings, easings, and the accessibility gate.
 *
 * The app is spatial, not decorated: everything moves along one small set of
 * curves so disparate surfaces feel like the same physical material.
 *
 * Accessibility: when the system animator scale is 0 (Battery Saver,
 * accessibility motion-off), ambient loops stay off and entrances render
 * their final state immediately — content is never hidden behind animation.
 */
object TideMotion {
    const val SNAPPY = 180        // micro feedback (pills, chips)
    const val SETTLE = 280        // card cascade, crossfades
    const val MORPH = 350         // chart mode changes
    const val REVEAL = 650        // curve draw-on, waterline rise
    const val STAGGER = 35        // per-item cascade delay
    const val CASCADE_MAX_ITEMS = 8

    val EaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val EaseOutBack = CubicBezierEasing(0.34f, 1.4f, 0.64f, 1f)
}

/** True while the system allows animation — ambient loops gate on this.
 *  Re-read on ON_RESUME so toggling the system setting and returning to the
 *  app takes effect without a process restart. */
@Composable
fun ambientMotionEnabled(): Boolean {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var allowed by remember {
        mutableStateOf(
            Settings.Global.getFloat(ctx.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f)
    }
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_RESUME) {
                allowed = Settings.Global.getFloat(ctx.contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    return allowed
}

/** True while the host lifecycle is at least STARTED — ambient/infinite loops
 *  must gate on this so they stop burning frames when the app isn't visible. */
@Composable
fun appForegrounded(): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var fg by remember {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, _ ->
            fg = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    return fg
}

/** User-facing animation intensity — "full" (ambient loops + entrances),
 *  "subtle" (entrances only, no idle loops), "off" (everything lands in its
 *  final state). Provided by MainActivity; defaults to full everywhere else. */
val LocalMotionLevel = compositionLocalOf { "full" }

/** Entrances + interaction specs — gated on the system animator scale and
 *  the user's "off". */
@Composable
fun motionEnabled(): Boolean =
    ambientMotionEnabled() && LocalMotionLevel.current != "off"

/** Idle/ambient loops (shimmer, ping, spinners) — the most expensive class of
 *  motion. Runs only when the app is visible AND motion is "full". */
@Composable
fun ambientLoopsEnabled(): Boolean =
    ambientMotionEnabled() && LocalMotionLevel.current == "full"

/** Spring spec honoring reduced motion — snaps instantly when the system
 *  animator scale is 0 or the user selected Motion → Off. */
@Composable
fun <T> motionSpec(spec: FiniteAnimationSpec<T>): FiniteAnimationSpec<T> =
    if (motionEnabled()) spec else snap()

/** Tactile press feedback shared by icon-level controls: quick squash to 92%
 *  with a springy release — the iOS "squish". Returns the interaction source
 *  to feed the control's `clickable`/`selectable` and the current scale.
 *  Under reduced motion the scale still applies, but instantly. */
@Composable
fun rememberPressScale(): Pair<MutableInteractionSource, State<Float>> {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val spec = motionSpec<Float>(
        spring(Spring.DampingRatioNoBouncy, Spring.StiffnessHigh))
    val scale = animateFloatAsState(if (pressed) 0.92f else 1f, spec,
        label = "pressScale")
    return src to scale
}

/**
 * One-shot cascade entrance — items rise 24dp and fade in, delayed
 * `index * 35ms` so a list feels like it pours in. Zero cost after first
 * composition: the Animatable settles and stays at 1.
 */
fun Modifier.cascade(key: Any, index: Int): Modifier = composed {
    val ambient = motionEnabled()
    var started by remember(key) { mutableFloatStateOf(if (ambient) 0f else 1f) }
    val p = remember(key) { Animatable(started) }
    LaunchedEffect(key) {
        if (p.value < 1f) {
            p.animateTo(
                1f, tween(TideMotion.SETTLE,
                    delayMillis = (index.coerceIn(0, TideMotion.CASCADE_MAX_ITEMS) *
                        TideMotion.STAGGER),
                    easing = TideMotion.EaseOut))
            started = 1f
        }
    }
    graphicsLayer {
        alpha = p.value
        translationY = (1f - p.value) * 24.dp.toPx()
    }
}
