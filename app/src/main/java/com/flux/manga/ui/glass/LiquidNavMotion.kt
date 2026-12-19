package com.flux.manga.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

internal object LiquidNavMotionSpec {
    const val DampingRatio = .72f
    const val Stiffness = 380f
    const val VelocityForFullStretch = 7f // tab widths / second
}

// The unified material and the independently placed tab content share one press and drag.
internal val LocalLiquidNavMotion = staticCompositionLocalOf<LiquidNavMotion?> { null }

/** Adapted from Kyant's DampedDragAnimation for caller-owned selection. See liquid-material-NOTICE. */
internal class LiquidNavMotion(initialIndex: Int) {
    val position = Animatable(initialIndex.coerceAtLeast(0).toFloat())
    val pressProgress = Animatable(0f)
    val panelOffsetPx = Animatable(0f)
    var isDragging by mutableStateOf(false)
    var lastIndex = initialIndex.coerceAtLeast(0)
        private set
    private var pressJob: Job? = null
    private var skipNextHop = false

    val strain: Float get() = if (position.isRunning || isDragging)
        (abs(position.velocity) / LiquidNavMotionSpec.VelocityForFullStretch).coerceIn(0f, 1f) else 0f
    val signedVelocity: Float get() = position.velocity
    val dropletScaleX: Float get() = (1f + .18f * pressProgress.value.coerceIn(0f, 1f)) /
        (1f - (abs(signedVelocity) / 10f * .7f).coerceIn(0f, .14f))
    val dropletScaleY: Float get() = (1f + .34f * pressProgress.value.coerceIn(0f, 1f)) *
        (1f - (abs(signedVelocity) / 10f * .25f).coerceIn(0f, .10f))

    fun beginPress(scope: CoroutineScope, enabled: Boolean) {
        pressJob?.cancel()
        if (enabled) pressJob = scope.launch {
            pressProgress.animateTo(1f, spring(dampingRatio = .65f, stiffness = 520f))
        }
    }

    fun dragBy(scope: CoroutineScope, deltaFraction: Float, deltaPx: Float, lastTabIndex: Int,
        maxPanelOffsetPx: Float) {
        val target = (position.value + deltaFraction).coerceIn(0f, lastTabIndex.toFloat())
        // Ease the panel's displacement from the down point, not the per-frame pointer delta.
        val drag = deltaPx.coerceIn(-maxPanelOffsetPx, maxPanelOffsetPx)
        val offset = if (maxPanelOffsetPx > 0f) drag * (2f - abs(drag) / maxPanelOffsetPx) else 0f
        scope.launch(start = CoroutineStart.UNDISPATCHED) { position.snapTo(target) }
        scope.launch(start = CoroutineStart.UNDISPATCHED) { panelOffsetPx.snapTo(offset) }
    }

    fun endPress(scope: CoroutineScope, snapIndex: Int?, enabled: Boolean, skipHopOnCommit: Boolean = false) {
        isDragging = false
        pressJob?.cancel()
        skipNextHop = skipHopOnCommit
        if (!enabled) {
            animateToTab(scope, snapIndex ?: lastIndex, enabled = false, withHop = false)
            return
        }
        pressJob = scope.launch { pressProgress.animateTo(0f, spring(.72f, 360f)) }
        scope.launch { panelOffsetPx.animateTo(0f, spring(.72f, 320f)) }
        if (snapIndex != null) animateToTab(scope, snapIndex, enabled, withHop = false)
    }

    fun animateToTab(scope: CoroutineScope, targetIndex: Int, enabled: Boolean, withHop: Boolean) {
        lastIndex = targetIndex
        val hopSuppressed = skipNextHop
        skipNextHop = false
        val target = targetIndex.toFloat()
        if (!enabled) {
            pressJob?.cancel()
            isDragging = false
            scope.launch { position.snapTo(target) }
            scope.launch { pressProgress.snapTo(0f) }
            scope.launch { panelOffsetPx.snapTo(0f) }
            return
        }
        val hop = withHop && !hopSuppressed && !isDragging && abs(position.value - target) > .1f
        scope.launch {
            position.animateTo(target, spring(LiquidNavMotionSpec.DampingRatio, LiquidNavMotionSpec.Stiffness))
        }
        if (hop) {
            pressJob?.cancel()
            pressJob = scope.launch {
                pressProgress.animateTo(.85f, tween(95, easing = FastOutSlowInEasing))
                pressProgress.animateTo(0f, spring(.70f, 320f))
            }
        }
    }
}

@Composable
internal fun rememberLiquidNavMotion(index: Int, motionEnabled: Boolean, allowHop: Boolean = true): LiquidNavMotion {
    val motion = remember { LiquidNavMotion(index) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(index, motionEnabled, allowHop) {
        val target = index.coerceAtLeast(0)
        // A drag release already retargeted the spring before notifying the caller.
        if (!motionEnabled || target != motion.lastIndex) {
            motion.animateToTab(scope, target, motionEnabled, withHop = allowHop)
        }
    }
    return motion
}
