package com.flux.manga.ui.glass

import android.animation.ValueAnimator
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlin.math.abs
import kotlin.math.roundToInt

/** Minimums and spacing, never a fixed container size. Height is measured from the slots. */
object LiquidNavLayoutTokens {
    val FloatingMargin = 18.dp
    val FloatingGap = 12.dp
    val SurfaceInset = 3.dp
    val MinimumItemHeight = 48.dp
    val ItemHorizontalPadding = 6.dp
    val ItemVerticalPadding = 3.dp
    val IconSize = 19.dp
    val ContentGap = 2.dp
    val RimWidth = 1.dp
    val Shape = GenericShape { size, _ ->
        addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(size.height / 2f)))
    }
    val LabelStyle = TextStyle(fontSize = 11.5.sp, lineHeight = 13.5.sp,
        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
}

/**
 * Adapted from Kyant's LiquidBottomTabs (see liquid-material-NOTICE.txt).
 * Selection belongs to the caller. Only the visible entries own input and accessibility.
 * A host that already handles system bars passes WindowInsets(0).
 */
@Composable
fun LiquidNavigationBar(
    items: List<LiquidNavItem>,
    selectedKey: String,
    onItemSelected: (String) -> Unit,
    tokens: LiquidGlassTokens,
    iconSlot: @Composable (LiquidNavItem, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    reduceMotion: Boolean = false,
    lowEffects: Boolean = false,
    frostedLens: Boolean = false,
    windowInsets: WindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
    contentPadding: PaddingValues = PaddingValues(horizontal = LiquidNavLayoutTokens.FloatingMargin,
        vertical = LiquidNavLayoutTokens.FloatingGap),
    labelSlot: @Composable (LiquidNavItem, Boolean) -> Unit = { item, _ -> Text(item.label) },
    overlaySlot: @Composable BoxScope.(LiquidNavItem, Boolean) -> Unit = { _, _ -> },
    surfaceSlot: @Composable BoxScope.() -> Unit = {
        Box(Modifier.matchParentSize().liquidGlass(tokens, lowEffects = lowEffects,
            effects = DockEffects(frostedLens = frostedLens)))
    },
    indicatorSlot: @Composable BoxScope.() -> Unit = {},
    accentIconSlot: @Composable (LiquidNavItem, Boolean) -> Unit = iconSlot,
    source: GraphicsLayer? = null,
    filtered: GraphicsLayer? = null,
    filteredOrigin: Offset = Offset.Zero,
    host: LayoutCoordinates? = null,
    effects: DockEffects = DockEffects(),
    observeContentChanges: () -> Unit = {},
    onEnhancementFailure: (String) -> Unit = {},
    themeProgress: Float = 0f,
) {
    if (items.isEmpty()) return
    val keys = items.map { it.key }
    require(keys.distinct().size == keys.size) { "LiquidNavItem keys must be unique" }
    val selectedIndex = keys.indexOf(selectedKey)
    val flatStyle = frostedLens
    val useDroplet = !lowEffects && !flatStyle
    val motionEnabled = enabled && !reduceMotion && !lowEffects && ValueAnimator.areAnimatorsEnabled()
    val motion = LocalLiquidNavMotion.current ?: key(keys) {
        rememberLiquidNavMotion(selectedIndex, motionEnabled, allowHop = !flatStyle)
    }
    val pressure = { if (motionEnabled && !flatStyle) motion.pressProgress.value.coerceIn(0f, 1f) else 0f }
    val follow = { if (motionEnabled && !flatStyle) motion.panelOffsetPx.value else 0f }
    val accentTabsLayer = if (useDroplet) rememberGraphicsLayer() else null
    val interactions = remember(keys) { keys.map { MutableInteractionSource() } }
    val textMeasurer = rememberTextMeasurer()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var barPositionInHost by remember(host) { mutableStateOf(Offset.Zero) }

    // Measure the stationary origin. Layer-only translations do not dispatch a layout callback.
    BoxWithConstraints(modifier.windowInsetsPadding(windowInsets).padding(contentPadding).fillMaxWidth()
        .onGloballyPositioned {
            if (host?.isAttached == true) barPositionInHost = host.localPositionOf(it, Offset.Zero)
        }, propagateMinConstraints = true) {
        require(constraints.hasBoundedWidth) { "LiquidNavigationBar requires a bounded parent width" }
        val width = constraints.maxWidth
        val density = LocalDensity.current
        val inset = with(density) { LiquidNavLayoutTokens.SurfaceInset.roundToPx() }
        val slotWidth = (width - inset * 2).coerceAtLeast(0).toFloat() / items.size
        val edges = IntArray(items.size + 1) { inset + (slotWidth * it).roundToInt() }
        val widest = items.maxOf { textMeasurer.measure(it.label, LiquidNavLayoutTokens.LabelStyle).size.width }
        val horizontal = slotWidth.toInt() >= widest + with(density) {
            (LiquidNavLayoutTokens.IconSize + LiquidNavLayoutTokens.ContentGap +
                LiquidNavLayoutTokens.ItemHorizontalPadding * 2).toPx()
        }
        val pillWidth = if (selectedIndex >= 0) edges[selectedIndex + 1] - edges[selectedIndex] else 0
        val position = {
            if (motionEnabled || motion.isDragging) motion.position.value.coerceIn(0f, items.lastIndex.toFloat())
            else selectedIndex.coerceAtLeast(0).toFloat()
        }
        val pillLeftPx = {
            val start = inset + (position() * slotWidth).roundToInt()
            (if (rtl) width - start - pillWidth else start).toFloat()
        }
        val pillScaleX = {
            if (flatStyle) {
                val strain = if (motionEnabled) (abs(motion.signedVelocity) / 14f).coerceIn(0f, .10f) else 0f
                val index = position()
                val room = minOf(index, items.lastIndex - index)
                (1f + strain).coerceAtMost(1f + 2f * room)
            } else {
                val stretch = if (motionEnabled) motion.dropletScaleX else 1f
                val index = position()
                val room = minOf(index, items.lastIndex - index)
                if (pressure() > .05f) stretch else stretch.coerceAtMost(1f + 2f * room)
            }
        }
        val pillScaleY = {
            if (flatStyle) {
                val strain = if (motionEnabled) (abs(motion.signedVelocity) / 14f).coerceIn(0f, .10f) else 0f
                1f - .35f * strain
            } else if (motionEnabled) motion.dropletScaleY else 1f
        }
        val clipMutedUnderPill = useDroplet && accentTabsLayer != null && selectedIndex >= 0
        val gestures = if (enabled && !lowEffects && items.size > 1 && slotWidth > 0f) {
            Modifier.dropletGestures(keys, items, selectedIndex, motion, motionEnabled, rtl,
                slotWidth, inset, allowPress = !flatStyle, onItemSelected = onItemSelected)
        } else Modifier
        Layout(modifier = Modifier.fillMaxWidth().selectableGroup().testTag("main-tabs")
            .then(gestures).graphicsLayer { translationX = follow() }, content = {
            CompositionLocalProvider(LocalLiquidNavPressure provides pressure) {
                Box(Modifier.graphicsLayer {
                    val breathe = 1f + 10.dp.toPx() / size.width.coerceAtLeast(1f) * pressure()
                    scaleX = breathe
                    scaleY = breathe
                }.drawWithContent {
                    drawContent()
                    val p = pressure()
                    if (p > 0f && effects.highlight) {
                        val center = Offset(pillLeftPx() + pillWidth / 2f, size.height / 2f)
                        val glow = Color.White.copy(alpha = (.22f - .10f * themeProgress) * p)
                        drawRoundRect(Brush.radialGradient(listOf(glow, Color.Transparent), center,
                            radius = maxOf(slotWidth, size.height)), cornerRadius = CornerRadius(size.height / 2f))
                    }
                }, content = surfaceSlot)
            }
            TabStrip(edges, inset) {
                items.forEachIndexed { index, item -> key(item.key) {
                    val selected = index == selectedIndex
                    val highlighted = if (flatStyle && motion.isDragging) {
                        index == motion.position.value.roundToInt().coerceIn(0, items.lastIndex)
                    } else selected
                    val available = enabled && item.enabled
                    val ink = when {
                        !available -> tokens.contentSubtle
                        (lowEffects || flatStyle) && highlighted -> tokens.contentPrimaryActive
                        else -> tokens.contentSecondaryMuted
                    }
                    val interaction = interactions[index]
                    val focused by interaction.collectIsFocusedAsState()
                    val pressed by interaction.collectIsPressedAsState()
                    val cutoutPath = remember { Path() }
                    val slotLeft = (if (rtl) width - edges[index + 1] else edges[index]).toFloat()
                    Box(Modifier.clip(LiquidNavLayoutTokens.Shape)
                        .selectable(selected = selected, enabled = available, role = Role.Tab,
                            interactionSource = interaction, indication = null, onClick = { onItemSelected(item.key) })
                        .semantics { contentDescription = item.label; traversalIndex = index.toFloat() }
                        .testTag("tab-${item.key}").drawWithContent {
                            drawContent()
                            if (available && (focused || pressed)) {
                                drawRoundRect(if (focused) tokens.contentPrimaryActive else tokens.activePillBorderGlow,
                                    cornerRadius = CornerRadius(size.height / 2f), style = Stroke(2.dp.toPx()))
                            }
                        }) {
                        Box(if (clipMutedUnderPill) Modifier.drawWithContent {
                            val left = pillLeftPx() - slotLeft
                            val hw = pillWidth * pillScaleX() / 2f
                            val hh = size.height * pillScaleY() / 2f
                            val cx = left + pillWidth / 2f
                            val cy = size.height / 2f
                            if (cx + hw > 0f && cx - hw < size.width) {
                                cutoutPath.reset()
                                cutoutPath.addRoundRect(RoundRect(cx - hw, cy - hh, cx + hw, cy + hh, CornerRadius(hh)))
                                clipPath(cutoutPath, ClipOp.Difference) { this@drawWithContent.drawContent() }
                            } else {
                                this@drawWithContent.drawContent()
                            }
                        } else Modifier) {
                            TabContents(item, selected, ink, horizontal, iconSlot, labelSlot,
                                Modifier.testTag("dock-label-${item.key}").clearAndSetSemantics { })
                        }
                        Box(Modifier.matchParentSize()) { overlaySlot(item, selected) }
                    }
                } }
            }
            if (accentTabsLayer != null) {
                // Record only. Nothing from the accent mirror is drawn directly into the window.
                TabStrip(edges, inset, Modifier.clearAndSetSemantics { }.drawWithContent {
                    accentTabsLayer.record { this@drawWithContent.drawContent() }
                }) {
                    items.forEachIndexed { index, item -> key(item.key) {
                        TabContents(item, index == selectedIndex,
                            if (enabled && item.enabled) tokens.contentPrimaryActive else tokens.contentSubtle,
                            horizontal, accentIconSlot, labelSlot)
                    } }
                }
            }
            if (selectedIndex >= 0) {
                val pillModifier = Modifier.graphicsLayer {
                    clip = false
                    scaleX = pillScaleX()
                    scaleY = pillScaleY()
                }
                if (flatStyle) {
                    FlatSlidingPill(pillModifier, tokens, themeProgress, indicatorSlot)
                } else {
                    LiquidDropletPill(
                        modifier = pillModifier,
                        tokens = tokens, frostedLens = frostedLens, lowEffects = lowEffects,
                        pressProgress = pressure, accentTabsLayer = accentTabsLayer, pillLeftPx = pillLeftPx,
                        insetPx = inset.toFloat(), source = source, filtered = filtered, filteredOrigin = filteredOrigin,
                        host = host, barPositionInHost = { barPositionInHost + Offset(follow(), 0f) },
                        effects = effects, observeContentChanges = observeContentChanges, themeProgress = themeProgress,
                        onEnhancementFailure = onEnhancementFailure, content = indicatorSlot,
                    )
                }
            }
        }) { measurables, bounds ->
            val entries = measurables[1].measure(bounds)
            val height = entries.height
            val fullSize = Constraints.fixed(width, height)
            val surface = measurables[0].measure(fullSize)
            val accentMirror = if (accentTabsLayer != null) measurables[2].measure(fullSize) else null
            val indicator = if (selectedIndex >= 0) measurables.last().measure(
                Constraints.fixed(pillWidth, (height - inset * 2).coerceAtLeast(0))) else null
            layout(width, height) {
                surface.place(0, 0, zIndex = 0f)
                entries.place(0, 0, zIndex = 1f)
                accentMirror?.place(0, 0, zIndex = 1f)
                indicator?.place(pillLeftPx().roundToInt(), inset, zIndex = if (lowEffects || flatStyle) .5f else 2f)
            }
        }
    }
}

/** Share integer slot boundaries and vertical centering between the real and recorded strips. */
@Composable
private fun TabStrip(edges: IntArray, inset: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val maxHeight = (constraints.maxHeight - 2 * inset).coerceAtLeast(0)
        val entries = measurables.mapIndexed { index, entry ->
            val width = edges[index + 1] - edges[index]
            entry.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = maxHeight))
        }
        val height = constraints.constrainHeight(entries.maxOf { it.height } + inset * 2)
        layout(constraints.maxWidth, height) {
            entries.forEachIndexed { index, entry ->
                entry.placeRelative(edges[index], (height - entry.height) / 2)
            }
        }
    }
}

@Composable
private fun TabContents(
    item: LiquidNavItem, selected: Boolean, ink: Color, horizontal: Boolean,
    iconSlot: @Composable (LiquidNavItem, Boolean) -> Unit,
    labelSlot: @Composable (LiquidNavItem, Boolean) -> Unit,
    labelModifier: Modifier = Modifier,
) {
    CompositionLocalProvider(LocalContentColor provides ink) {
        ProvideTextStyle(LiquidNavLayoutTokens.LabelStyle) {
            Box(Modifier.fillMaxWidth().heightIn(min = LiquidNavLayoutTokens.MinimumItemHeight),
                contentAlignment = Alignment.Center) {
                val padding = Modifier.fillMaxWidth().padding(horizontal = LiquidNavLayoutTokens.ItemHorizontalPadding,
                    vertical = LiquidNavLayoutTokens.ItemVerticalPadding)
                @Composable fun Icon() {
                    Box(Modifier.size(LiquidNavLayoutTokens.IconSize).clearAndSetSemantics { },
                        contentAlignment = Alignment.Center) { iconSlot(item, selected) }
                }
                @Composable fun Label() {
                    Box(labelModifier) { labelSlot(item, selected) }
                }
                if (horizontal) Row(padding, horizontalArrangement = Arrangement.spacedBy(
                    LiquidNavLayoutTokens.ContentGap, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon()
                    Label()
                } else Column(padding, horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(LiquidNavLayoutTokens.ContentGap)) {
                    Icon()
                    Label()
                }
            }
        }
    }
}

@Composable
private fun Modifier.dropletGestures(
    keys: List<String>, items: List<LiquidNavItem>, selectedIndex: Int, motion: LiquidNavMotion,
    motionEnabled: Boolean, rtl: Boolean, slotWidth: Float, inset: Int, allowPress: Boolean, onItemSelected: (String) -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val currentIndex by rememberUpdatedState(selectedIndex)
    val currentItems by rememberUpdatedState(items)
    val select by rememberUpdatedState(onItemSelected)
    return pointerInput(keys, motionEnabled, rtl, slotWidth, inset, allowPress) {
        val maxOffset = if (motionEnabled && allowPress) 4.dp.toPx() else 0f
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val downX = down.position.x
            val startX = if (rtl) size.width - downX else downX
            val downSlot = ((startX - inset) / slotWidth).toInt().coerceIn(0, keys.lastIndex)
            if (!currentItems[downSlot].enabled || down.isConsumed) return@awaitEachGesture
            val downPos = if (downSlot == currentIndex && abs(motion.position.value - currentIndex) <= .25f) {
                motion.position.value
            } else downSlot.toFloat()
            var previous = currentIndex
            var dragged = false
            var released = false
            if (allowPress) motion.beginPress(scope, motionEnabled)
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    val dx = change.position.x - downX
                    val dy = change.position.y - down.position.y
                    if (!dragged && abs(dy) > viewConfiguration.touchSlop && abs(dy) > abs(dx)) break
                    if (!dragged && abs(dx) > viewConfiguration.touchSlop) {
                        dragged = true
                        motion.isDragging = true
                    }
                    if (dragged) {
                        // Consume before selectable sees the move/up. Taps retain its normal click path.
                        change.consume()
                        val target = downPos + (if (rtl) -dx else dx) / slotWidth
                        motion.dragBy(scope, target - motion.position.value, dx / size.width * maxOffset,
                            keys.lastIndex, maxOffset)
                        val crossed = target.roundToInt().coerceIn(0, keys.lastIndex)
                        if (crossed != previous && motionEnabled && currentItems[crossed].enabled) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        previous = crossed
                    }
                    if (!change.pressed) {
                        released = true
                        break
                    }
                }
            } finally {
                val target = motion.position.value.roundToInt().coerceIn(0, keys.lastIndex)
                val commit = dragged && released && currentItems[target].enabled
                val commitNew = commit && target != currentIndex
                // Keep caller-owned selection authoritative: if the caller ignores onItemSelected,
                // the pill springs back to currentIndex instead of stranding on the dragged slot.
                motion.endPress(scope, if (dragged) currentIndex.coerceAtLeast(0) else null,
                    motionEnabled, skipHopOnCommit = commitNew)
                if (commitNew) select(keys[target])
            }
        }
    }
}
