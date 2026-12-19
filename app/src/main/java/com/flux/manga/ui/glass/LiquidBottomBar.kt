package com.flux.manga.ui.glass

import com.flux.manga.R
import com.flux.manga.ui.LucideIcon
import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.flux.manga.ui.navigation.MainTab
import com.flux.manga.ui.navigation.PrototypeWorld
import com.flux.manga.ui.navigation.tabTitle
import com.flux.manga.traceMeasure

@Composable
fun liquidDockHeight(): Dp = LiquidNavLayoutTokens.MinimumItemHeight + LiquidNavLayoutTokens.SurfaceInset * 2

/** Foreground icon size; container geometry is measured by LiquidMetaballBar. */
private object DockGeometry {
    const val Icon = 19
}

private fun MaterialBounds.pressed(scale: Float, offsetX: Float = 0f): MaterialBounds {
    if (scale == 1f && offsetX == 0f) return this
    val dx = width * (scale - 1f) / 2f
    val dy = height * (scale - 1f) / 2f
    return MaterialBounds(left + offsetX - dx, top - dy, right + offsetX + dx, bottom + dy, cornerRadius?.times(scale))
}

/** Static surfaces and the shared merge/split contour keep foreground content separate. */
object LiquidShapeRenderer {
    fun outline(size: Size, scale: Offset = Offset(1f, 1f), path: Path = Path()) = path.apply {
        reset()
        val dx = size.width * (scale.x - 1f) / 2
        val dy = size.height * (scale.y - 1f) / 2
        addRoundRect(RoundRect(-dx, -dy, size.width + dx, size.height + dy, CornerRadius(size.height * scale.y / 2)))
    }
}

/** Surface draws only sampled background and material; content is always drawn afterward. */
@Composable
fun GlassSurface(
    modifier: Modifier,
    palette: GlassPalette,
    source: GraphicsLayer?,
    filtered: GraphicsLayer?,
    filteredOrigin: Offset,
    host: LayoutCoordinates?,
    tint: Boolean,
    observeContentChanges: () -> Unit,
    deformation: () -> Offset = { Offset(1f, 1f) },
    opaque: Boolean = false,
    frostedLens: Boolean = false,
    highlighted: Boolean = false,
    materialVisible: Boolean = true,
    outline: ((Size, Path) -> Path)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    var position by remember { mutableStateOf(Offset.Zero) }
    var located by remember { mutableStateOf(false) }
    Box(modifier.onGloballyPositioned { local ->
        located = host?.isAttached == true
        if (located) position = host!!.localPositionOf(local, Offset.Zero)
    }.drawWithCache {
        val shape = Path()
        val stroke = Stroke(1.dp.toPx())
        val light = palette.background.luminance() > .5f
        val highlight = if (frostedLens) opticalRimBrush(size) else classicOpticalRimBrush(size)
        val bottomShade = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .08f)),
            startY = size.height - 2.dp.toPx(), endY = size.height)
        val topLight = Brush.verticalGradient(listOf(Color.White.copy(alpha = .22f), Color.Transparent),
            startY = 0f, endY = 1.dp.toPx())
        val rimLight = Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (light) .92f else .12f),
            .46f to palette.outline, 1f to palette.outline)
        onDrawWithContent { com.flux.manga.traceWork("FluxDockDraw") {
            if (!materialVisible) { drawContent(); return@traceWork }
            if (outline != null) outline(size, shape) else LiquidShapeRenderer.outline(size, deformation(), shape)
            if (opaque) {
                drawPath(shape, GlassTokens.opaqueFill(light))
                drawPath(shape, GlassTokens.opaqueOutline(light), style = stroke)
            } else if (frostedLens) {
                drawPath(shape, palette.fill)
                drawPath(shape, rimLight, style = stroke)
            } else {
                clipPath(shape) {
                    if (source != null && located) {
                        observeContentChanges()
                        if (filtered != null) translate(filteredOrigin.x - position.x, filteredOrigin.y - position.y) { drawLayer(filtered) }
                        else translate(-position.x, -position.y) { drawLayer(source) }
                    }
                    drawPath(shape, palette.fill)
                    if (tint) drawPath(shape, palette.tint.copy(alpha = palette.tintAlpha))
                    drawRect(bottomShade)
                    drawRect(topLight)
                }
                drawPath(shape, palette.outline, style = stroke)
                drawPath(shape, highlight, style = stroke)
            }
            drawContent()
        } }
    }, content = content)
}

@Composable
fun LiquidBottomBar(
    world: PrototypeWorld,
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    onSwitch: () -> Unit,
    modifier: Modifier = Modifier,
    switchEnabled: Boolean = true,
    effects: DockEffects = DockEffects(),
    source: GraphicsLayer? = null,
    filtered: GraphicsLayer? = null,
    filteredOrigin: Offset = Offset.Zero,
    host: LayoutCoordinates? = null,
    observeContentChanges: () -> Unit = {},
    positioned: (LayoutCoordinates) -> Unit = {},
    motion: WorldMotion? = null,
    onSwitchAt: ((Offset) -> Unit)? = null,
    onEnhancementFailure: (String) -> Unit = {},
    enhancementFailure: String? = null,
    longPressToEnter: Boolean = false,
    onHeightChanged: (Dp) -> Unit = {},
) {
    val requireHold = world == PrototypeWorld.SFW && longPressToEnter
    val context = LocalContext.current
    val viewConfiguration = LocalViewConfiguration.current
    val holdConfiguration = remember(viewConfiguration, requireHold) {
        object : ViewConfiguration by viewConfiguration {
            override val longPressTimeoutMillis: Long = if (requireHold) 1500L else viewConfiguration.longPressTimeoutMillis
        }
    }
    val momentumMaterial = !effects.frostedLens && motion?.pending == true && motion.animationsEnabled && !effects.lowEffects
    val materialEffects = if (momentumMaterial) effects.copy(fusion = true, highlight = true) else effects
    val unified = materialEffects.unifiedMaterial(android.os.Build.VERSION.SDK_INT) && enhancementFailure == null
    val themeProgress = if (motion?.pending == true) motion.themeProgress() else if (world == PrototypeWorld.SFW) 0f else 1f
    val theme = LiquidThemePalette.at(themeProgress, effects.frostedLens)
    val navTokens = LiquidGlassTokens.at(themeProgress, effects.frostedLens)
    val originalPalette = GlassTokens.paletteAt(themeProgress)
    val palette = originalPalette.copy(fill = navTokens.glassSurfaceBase,
        outline = if (effects.frostedLens) navTokens.glassSpecularRimDim else originalPalette.outline,
        tintAlpha = if (effects.frostedLens) 0f else originalPalette.tintAlpha)
    val fallbackShadow = when {
        unified || effects.lowEffects -> Modifier
        effects.frostedLens -> {
            val shadowTint = lerp(Color(0xFF1D3566).copy(alpha = .24f), Color.Black.copy(alpha = .55f), themeProgress)
            Modifier.shadow(if (themeProgress < .5f) 8.dp else 10.dp, LiquidNavLayoutTokens.Shape,
                clip = false, ambientColor = shadowTint, spotColor = shadowTint)
        }
        else -> Modifier.shadow(6.dp, LiquidNavLayoutTokens.Shape, clip = false)
    }
    val items = MainTab.primary.map { LiquidNavItem(it.name, tabTitle(it)) }
    val reduceMotion = effects.reduceMotion || effects.lowEffects || !ValueAnimator.areAnimatorsEnabled()
    val interactive = motion?.pending != true
    val navMotion = rememberLiquidNavMotion(MainTab.primary.indexOf(selected), interactive && !reduceMotion,
        allowHop = !effects.frostedLens)
    val breathePx = with(LocalDensity.current) { 10.dp.toPx() }
    val switchInteraction = remember { MutableInteractionSource() }
    val switchPressed by switchInteraction.collectIsPressedAsState()
    val switchScale by animateFloatAsState(
        if (interactive && switchEnabled && switchPressed && !reduceMotion) {
            if (effects.frostedLens) .94f else 1.10f
        } else 1f,
        if (interactive && !reduceMotion) spring(.65f, 520f) else snap(), label = "dock-switch-press")
    LiquidMetaballBar(world, motion,
        modifier.traceMeasure("Dock").fillMaxWidth().padding(horizontal = LiquidNavLayoutTokens.FloatingMargin)
            .onGloballyPositioned(positioned).testTag("liquid-bottom-bar")
            .semantics { isTraversalGroup = true; traversalIndex = 2f },
        onHeightChanged = onHeightChanged,
        detachedPodContent = { pod, placement ->
            GlassSurface(placement.graphicsLayer {
                scaleX = switchScale
                scaleY = switchScale
            }.then(fallbackShadow).testTag("dock-circle"), palette.copy(fill = theme.detachedPodSurface),
                source, filtered, filteredOrigin, host, effects.tint, observeContentChanges,
                opaque = effects.lowEffects, frostedLens = effects.frostedLens, highlighted = true, materialVisible = !unified,
                outline = { size, path -> path.apply {
                    reset(); addRoundRect(RoundRect(0f, 0f, size.width, size.height,
                        CornerRadius(size.height * LiquidMomentumSpec.PodCornerFraction)))
                } }) {
                val activate = { if (onSwitchAt != null && motion?.plannedImpact() != null)
                    onSwitchAt(motion.plannedImpact()!!) else onSwitch() }
                CompositionLocalProvider(LocalViewConfiguration provides holdConfiguration) {
                    val hit = if (pod.enabled) Modifier.combinedClickable(enabled = switchEnabled, role = Role.Button,
                        interactionSource = switchInteraction, indication = LocalIndication.current,
                        onClickLabel = if (requireHold) "显示长按提示" else pod.label,
                        onLongClickLabel = if (requireHold) "长按 1.5 秒进入里世界" else null,
                        onLongClick = if (requireHold) activate else null,
                        onClick = {
                            if (requireHold) android.widget.Toast.makeText(context, "请长按切换键 1.5 秒进入", android.widget.Toast.LENGTH_SHORT).show()
                            else activate()
                        }).semantics {
                            contentDescription = if (requireHold) "长按 1.5 秒进入里世界" else pod.label
                            traversalIndex = if (pod.side == DetachedPodSide.Left) -1f else 3f
                        }.testTag("switch-world")
                    else Modifier.clearAndSetSemantics { }
                    Box(Modifier.fillMaxSize().clip(RoundedCornerShape((LiquidMomentumSpec.PodCornerFraction * 100).toInt()))
                        .then(hit), contentAlignment = Alignment.Center) {
                        val isInner = themeProgress >= 0.5f
                        SwitchGlyph(theme.contentPrimaryActive, isInner, Modifier.graphicsLayer {
                            rotationZ = if (isInner) (1f - themeProgress) * -90f else themeProgress * 90f
                        })
                    }
                }
            }
        },
        navItemContent = { placement -> CompositionLocalProvider(LocalLiquidNavMotion provides navMotion) {
            LiquidNavigationBar(items = items, selectedKey = selected.name,
                onItemSelected = { key -> onSelect(MainTab.primary.first { it.name == key }) },
                tokens = navTokens, enabled = interactive, reduceMotion = reduceMotion,
                lowEffects = effects.lowEffects, frostedLens = effects.frostedLens,
                modifier = placement.testTag("dock-pod"),
                windowInsets = WindowInsets(0), contentPadding = PaddingValues(0.dp),
                iconSlot = { item, _ -> TabGlyph(MainTab.valueOf(item.key)) },
                accentIconSlot = { item, _ ->
                    LucideIcon(tabGlyphDrawable(MainTab.valueOf(item.key)), Modifier.size(DockGeometry.Icon.dp))
                },
                source = source, filtered = filtered, filteredOrigin = filteredOrigin, host = host,
                effects = effects, observeContentChanges = observeContentChanges,
                onEnhancementFailure = onEnhancementFailure, themeProgress = themeProgress,
                surfaceSlot = {
                    if (!unified) Box(Modifier.fillMaxSize().then(fallbackShadow).liquidGlass(navTokens, lowEffects = effects.lowEffects,
                        source = source, filtered = filtered, filteredOrigin = filteredOrigin, host = host,
                        effects = if (enhancementFailure != null) effects.copy(refraction = false, fusion = false) else effects,
                        observeContentChanges = observeContentChanges,
                        paintSurface = !unified, onEnhancementFailure = onEnhancementFailure))
                },
                indicatorSlot = {})
        } },
        materialContent = { frame, side ->
            // One material contour: no independent square/capsule rims across a connected neck.
            if (unified) LiquidDockMaterial(Modifier.matchParentSize(), palette, materialEffects, source, filtered, filteredOrigin, host,
                circleSize = side, gap = LiquidNavLayoutTokens.FloatingGap, frame = {
                    // Leave the merge/split timeline untouched throughout a world handoff.
                    if (!interactive || reduceMotion) frame else {
                        val p = navMotion.pressProgress.value.coerceIn(0f, 1f)
                        val follow = navMotion.panelOffsetPx.value
                        if (p == 0f && follow == 0f && switchScale == 1f) frame else frame.copy(
                            circle = frame.circle.pressed(switchScale),
                            bud = frame.bud.pressed(switchScale),
                            pod = frame.pod.pressed(1f + breathePx / frame.pod.width.coerceAtLeast(1f) * p, follow),
                        )
                    }
                },
                observeContentChanges = observeContentChanges, onFailure = onEnhancementFailure, themeProgress = themeProgress)
        })

}

@Composable
private fun SwitchGlyph(ink: Color, isInner: Boolean, modifier: Modifier = Modifier) {
    val glyph = if (isInner) R.drawable.lucide_sun else R.drawable.lucide_moon
    LucideIcon(glyph, modifier.size(22.dp).testTag("dock-switch-icon"), ink)
}

@Composable
private fun TabGlyph(tab: MainTab) {
    LucideIcon(tabGlyphDrawable(tab), Modifier.size(DockGeometry.Icon.dp).testTag("dock-icon-${tab.name}"))
}

private fun tabGlyphDrawable(tab: MainTab): Int = when (tab) {
    MainTab.HOME -> R.drawable.lucide_house
    MainTab.LIBRARY -> R.drawable.lucide_book_open
    MainTab.TAGS -> R.drawable.lucide_tag
    MainTab.SEARCH -> R.drawable.lucide_search
    MainTab.DISCOVER -> R.drawable.lucide_compass
}

@Composable
fun DockEffectsDialog(effects: DockEffects, change: (DockEffects) -> Unit, failure: String? = null, dismiss: () -> Unit) {
    com.flux.manga.ui.pages.ReferenceDialog(onDismissRequest = dismiss, title = { Text("底栏显示效果") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            com.flux.manga.ui.pages.DockEffectControls(effects, change, failure)
        }
    }, confirmButton = { TextButton(onClick = dismiss, modifier = Modifier.testTag("dock-settings-close")) { Text("完成") } })
}
