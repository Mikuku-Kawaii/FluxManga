package com.flux.manga.ui.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

private const val ActivePress = .005f

@Composable
fun LiquidNavPillIndicator(modifier: Modifier = Modifier, tokens: LiquidGlassTokens? = null,
    lowEffects: Boolean = false, frostedLens: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    if (!frostedLens) ClassicNavPillIndicator(modifier, tokens, lowEffects, content)
    else FlatSlidingPill(modifier, tokens ?: LiquidGlassTokens.at(0f, true), themeProgress = 0f, content = content)
}

/** BotLine-inspired flat sliding pill: no backdrop sampling, blur, shader or glass rim glow. */
@Composable
internal fun FlatSlidingPill(
    modifier: Modifier,
    tokens: LiquidGlassTokens,
    themeProgress: Float,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.testTag("dock-selection").drawWithCache {
        val start = tokens.activePillSurface
        val end = lerp(start, tokens.contentPrimaryActive, if (themeProgress < .5f) .08f else .10f)
        val fill = Brush.linearGradient(listOf(start, end), end = Offset(size.width, size.height))
        onDrawBehind {
            if (size.minDimension > 0f) {
                drawRoundRect(fill, cornerRadius = CornerRadius(size.height / 2f))
            }
        }
    }, content = content)
}

/** Only the accent replay and the authorized page source enter the lens. */
@Composable
internal fun LiquidDropletPill(
    modifier: Modifier,
    tokens: LiquidGlassTokens,
    frostedLens: Boolean,
    lowEffects: Boolean,
    pressProgress: () -> Float = { 0f },
    accentTabsLayer: GraphicsLayer? = null,
    pillLeftPx: () -> Float = { 0f },
    insetPx: Float = 0f,
    source: GraphicsLayer? = null,
    filtered: GraphicsLayer? = null,
    filteredOrigin: Offset = Offset.Zero,
    host: LayoutCoordinates? = null,
    barPositionInHost: () -> Offset = { Offset.Zero },
    effects: DockEffects = DockEffects(),
    observeContentChanges: () -> Unit = {},
    themeProgress: Float = 0f,
    onEnhancementFailure: (String) -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    val useShader = !lowEffects && !effects.reduceMotion && accentTabsLayer != null
    var effectFailed by remember { mutableStateOf(false) }
    val dropletShader = if (Build.VERSION.SDK_INT >= 33 && useShader && !effectFailed) {
        remember { runCatching { RuntimeShader(LiquidDropletShader) }.getOrNull() }
    } else null
    if (Build.VERSION.SDK_INT >= 33 && useShader && dropletShader == null) LaunchedEffect(Unit) {
        onEnhancementFailure("水滴透镜暂不可用，已使用基础外观。")
    }
    // A change of the session-owned source must also release the previous lens recording.
    val dropletLayer = if (dropletShader != null) key(source, filtered) { rememberGraphicsLayer() } else null
    val shadow = if (!lowEffects && dropletLayer == null) Modifier.graphicsLayer {
        val p = pressProgress().coerceIn(0f, 1f)
        shape = LiquidNavLayoutTokens.Shape
        clip = false
        shadowElevation = if (p >= ActivePress) 6.dp.toPx() * p else 0f
    } else Modifier
    Box(modifier.testTag("dock-selection").then(shadow).drawWithCache {
        val capsule = Path().apply {
            addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(size.height / 2f)))
        }
        val rim = pillRim(size, tokens, frostedLens, lowEffects)
        val stroke = Stroke((if (lowEffects) 1.2.dp else 1.dp).toPx() * 2f)
        val rest = if (!lowEffects) tokens.activePillSurface
            else if (tokens.glassSurfaceBase.luminance() > .5f) WorldColors.LightSelected else WorldColors.DarkSelected
        val background = lerp(WorldColors.LightBackground, WorldColors.DarkBackground, themeProgress)
        val pad = 20.dp.toPx()
        val extent = IntSize(ceil(size.width + pad * 2).toInt(), ceil(size.height + pad * 2).toInt())
        val pillCenter = size.center
        var lastPress = -1f

        // Rebuild the glass under magnified ink so no unscaled copy shows through on API 31–32.
        fun DrawScope.drawLensBase(left: Float, padding: Float, p: Float, backdrop: GraphicsLayer?) {
            drawRect(background)
            if (backdrop != null) {
                val bar = barPositionInHost()
                val x = padding - bar.x - left
                val y = padding - bar.y - insetPx
                if (filtered != null) translate(x + filteredOrigin.x, y + filteredOrigin.y) {
                    drawLayer(filtered)
                } else translate(x, y) { drawLayer(backdrop) }
            }
            drawRect(tokens.glassSurfaceBase)
            drawRect(rest.copy(alpha = rest.alpha * (1f - p)))
        }

        fun DrawScope.replayTabs(left: Float, padding: Float, magnification: Float) {
            if (lowEffects || accentTabsLayer == null) return
            scale(magnification, pivot = pillCenter + Offset(padding, padding)) {
                translate(padding - left, padding - insetPx) { drawLayer(accentTabsLayer) }
            }
        }

        onDrawWithContent {
            val p = if (lowEffects) 0f else pressProgress().coerceIn(0f, 1f)
            val left = pillLeftPx()
            val active = p >= ActivePress
            val backdrop = if (active && effects.backdropEnabled && host?.isAttached == true) source else null
            if (backdrop != null) observeContentChanges()
            if (!active && lastPress >= ActivePress) {
                dropletLayer?.renderEffect = null
                lastPress = -1f
            }
            if (active && Build.VERSION.SDK_INT >= 33 && dropletShader != null && dropletLayer != null) {
                // A RenderEffect captures uniforms. A moving finger or scrolling page alone
                // only needs a new recording when the pressure stays constant.
                if (lastPress != p) {
                    try {
                        dropletLayer.renderEffect = dropletEffect(dropletShader, extent, pad, p,
                            frostedLens, effects, themeProgress)
                        lastPress = p
                    } catch (_: RuntimeException) {
                        effectFailed = true
                    }
                }
                if (!effectFailed) {
                    dropletLayer.record(size = extent) {
                        drawLensBase(left, pad, p, backdrop)
                        replayTabs(left, pad, 1f + .08f * p)
                    }
                    translate(-pad, -pad) { drawLayer(dropletLayer) }
                    drawContent()
                    return@onDrawWithContent
                }
            }

            // No effect or backdrop recording at rest. Older devices keep the same clipped replay.
            clipPath(capsule) {
                if (active) drawLensBase(left, 0f, p, backdrop) else drawRect(rest)
                replayTabs(left, 0f, if (active) 1f + .06f * p else 1f)
                drawPath(capsule, rim, style = stroke)
            }
            drawContent()
        }
    }, content = content)
}

@RequiresApi(33)
private fun DrawScope.dropletEffect(
    shader: RuntimeShader, extent: IntSize, pad: Float, p: Float,
    frosted: Boolean, effects: DockEffects, themeProgress: Float,
): androidx.compose.ui.graphics.RenderEffect {
    shader.setFloatUniform("resolution", extent.width.toFloat(), extent.height.toFloat())
    shader.setFloatUniform("capsule", pad, pad, pad + size.width, pad + size.height)
    shader.setFloatUniform("cornerRadius", size.height / 2f)
    val refract = effects.refractionEnabled(33)
    shader.setFloatUniform("refractionHeight", if (refract) (if (frosted) 10f else 10f).dp.toPx() * p else 1f)
    shader.setFloatUniform("refractionAmount", if (refract) (if (frosted) 10f else 14f).dp.toPx() * p else 0f)
    shader.setFloatUniform("dispersionAmount", if (refract && !frosted) 3.5.dp.toPx() * p else 0f)
    shader.setFloatUniform("lensMagnification", if (refract) (if (frosted) .025f else .07f) * p else 0f)
    shader.setFloatUniform("highlightStrength", if (effects.highlight) p else 0f)
    shader.setFloatUniform("innerShadowRadius", 8.dp.toPx() * p)
    shader.setFloatUniform("shadowOffsetY", 4.dp.toPx() * p)
    shader.setFloatUniform("shadowRadius", 8.5.dp.toPx() * p)
    shader.setFloatUniform("rimWidth", 2.dp.toPx())
    val tint = lerp(Color.White.copy(alpha = if (frosted) .18f else .06f),
        Color.White.copy(alpha = if (frosted) .10f else .04f), themeProgress)
    shader.setColorUniform("surfaceTint", tint.copy(alpha = tint.alpha * p).toArgb())
    shader.setColorUniform("rimBright", lerp(Color.White.copy(alpha = .95f),
        Color.White.copy(alpha = .58f), themeProgress).toArgb())
    shader.setColorUniform("innerShadowColor", lerp(Color(0xFF0E1420).copy(alpha = .16f),
        Color.Black.copy(alpha = .36f), themeProgress).toArgb())
    shader.setColorUniform("dropShadowColor", lerp(Color(0xFF0E1420).copy(alpha = .18f),
        Color.Black.copy(alpha = .48f), themeProgress).toArgb())
    return RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
}

/** Quiet outer rim shared by the frosted dock and its detached world switch. */
internal fun opticalRimBrush(size: Size) = Brush.linearGradient(
    0f to Color.White.copy(alpha = .28f), .30f to Color.White.copy(alpha = .20f),
    .50f to Color.White.copy(alpha = .06f), .80f to Color.White.copy(alpha = .14f),
    1f to Color.White.copy(alpha = .18f), start = Offset.Zero, end = Offset(size.width, size.height))
