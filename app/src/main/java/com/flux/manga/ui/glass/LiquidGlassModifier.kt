package com.flux.manga.ui.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/** Slot-local feedback, read in draw so presses do not remeasure the navigation items. */
internal val LocalLiquidNavPressure = staticCompositionLocalOf<() -> Float> { { 0f } }

/**
 * Material only: replays the existing host's background, never records its children.
 * The host owns the single API 31+ blur/saturation pass and session-keyed layer lifetime.
 * API 33 refraction uses the existing licensed SDF shader; no bitmap readback or new sampler.
 */
@Composable
fun Modifier.liquidGlass(
    tokens: LiquidGlassTokens,
    active: Boolean = false,
    lowEffects: Boolean = false,
    pressure: () -> Float = LocalLiquidNavPressure.current,
    source: GraphicsLayer? = null,
    filtered: GraphicsLayer? = null,
    filteredOrigin: Offset = Offset.Zero,
    host: LayoutCoordinates? = null,
    effects: DockEffects = DockEffects(),
    observeContentChanges: () -> Unit = {},
    // The existing unified outer dock may already paint the pod's sampled background.
    paintSurface: Boolean = true,
    onEnhancementFailure: (String) -> Unit = {},
): Modifier {
    // Both indicators layer their own fill and rim over the single outer backdrop.
    if (active || !paintSurface) return this
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var samplePosition by remember { mutableStateOf(Offset.Zero) }
    val opaque = lowEffects || effects.lowEffects
    val flatStyle = effects.frostedLens
    val refraction = !opaque && !flatStyle && source != null && effects.refractionEnabled(Build.VERSION.SDK_INT)
    var effectFailed by remember { mutableStateOf(false) }
    val shader = if (Build.VERSION.SDK_INT >= 33 && refraction && !effectFailed) rememberNavRefraction(onEnhancementFailure) else null
    if (effectFailed) LaunchedEffect(Unit) {
        onEnhancementFailure("增强材质暂不可用，已使用基础外观。重开应用后可再次尝试。")
    }
    val layer = if (shader != null) rememberGraphicsLayer() else null
    return onGloballyPositioned {
        coordinates = it
        if (host?.isAttached == true) samplePosition = host.localPositionOf(it, Offset.Zero)
    }.drawWithCache {
        val stroke = Stroke(LiquidNavLayoutTokens.RimWidth.toPx() * 2f)
        val radius = size.height / 2f
        val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(radius))) }
        val pad = GlassTokens.MaterialPaddingDp.dp.toPx()
        val extent = IntSize(ceil(size.width + pad * 2).toInt(), ceil(size.height + pad * 2).toInt())
        val light = tokens.glassSurfaceBase.luminance() > .5f
        val tintAlpha = if (effects.frostedLens) .015f
            else if (light) GlassTokens.Light.tintAlpha else GlassTokens.Dark.tintAlpha
        val base = if (opaque) GlassTokens.opaqueFill(light) else tokens.glassSurfaceBase
        val outline = if (opaque) GlassTokens.opaqueOutline(light) else tokens.glassSpecularRimDim
        val bright = tokens.glassSpecularRimBright
        val edge = if (effects.frostedLens) opticalRimBrush(size) else classicOpticalRimBrush(size)
        val inner = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .08f)),
            startY = size.height - 2.dp.toPx(), endY = size.height)
        val topLight = Brush.verticalGradient(listOf(Color.White.copy(alpha = .22f), Color.Transparent),
            startY = 0f, endY = 1.dp.toPx())
        val refractionEffect = if (Build.VERSION.SDK_INT >= 33 && shader != null) {
            runCatching {
                navRefractionEffect(shader, extent, pad, size, radius,
                    if (effects.frostedLens) 16.dp.toPx() else GlassTokens.RefractionEdgeDp.dp.toPx(),
                    if (effects.frostedLens) 12.dp.toPx() else GlassTokens.RefractionAmountDp.dp.toPx(),
                    if (effects.frostedLens) .01f else .02f, 2.dp.toPx())
            }.onFailure { effectFailed = true }.getOrNull()
        } else null
        val lensEffect = refractionEffect?.asComposeRenderEffect()
        // Stable, sparse grain: cached positions, no random generator or timer per frame.
        val grain = if (opaque) emptyList() else List(48) { index ->
            Offset(((index * 37 % 101) / 101f) * size.width, ((index * 61 % 103) / 103f) * size.height)
        }
        val rimLight = Brush.verticalGradient(0f to tokens.glassSpecularRimBright,
            .46f to tokens.glassSpecularRimDim, 1f to tokens.glassSpecularRimDim)
        onDrawWithContent {
            if (size.minDimension > 0f) {
                if (flatStyle && !opaque) {
                    drawPath(shape, tokens.glassSurfaceBase)
                    drawPath(shape, rimLight, style = Stroke(LiquidNavLayoutTokens.RimWidth.toPx()))
                } else {
                val local = coordinates
                val sampled = !opaque && effects.backdropEnabled && source != null &&
                    host?.isAttached == true && local?.isAttached == true
                clipPath(shape) {
                    if (sampled) {
                        observeContentChanges()
                        val position = samplePosition
                        if (lensEffect != null && layer != null) {
                            layer.renderEffect = lensEffect
                            layer.record(size = extent) {
                                if (filtered != null) translate(pad + filteredOrigin.x - position.x,
                                    pad + filteredOrigin.y - position.y) { drawLayer(filtered) }
                                else translate(pad - position.x, pad - position.y) { drawLayer(source!!) }
                            }
                            translate(-pad, -pad) { drawLayer(layer) }
                        } else if (filtered != null) translate(filteredOrigin.x - position.x,
                            filteredOrigin.y - position.y) { drawLayer(filtered) }
                        else translate(-position.x, -position.y) { drawLayer(source!!) }
                    }
                    drawRect(base)
                    if (!opaque) {
                        if (effects.tint) drawRect(tokens.activeAmbientGlow.copy(alpha = tintAlpha))
                        drawRect(inner)
                        drawRect(topLight)
                        grain.forEach { drawCircle(bright.copy(alpha = .012f), .35.dp.toPx(), it) }
                    }
                    drawPath(shape, outline, style = stroke)
                    if (!opaque) {
                        drawPath(shape, edge, style = stroke)
                        val press = pressure().coerceIn(0f, 1f)
                        if (press > 0f) drawPath(shape, bright.copy(alpha = .9f * press), style = stroke)
                    }
                }
                }
            }
            // Foreground is never passed through the lens / blur effect.
            drawContent()
        }
    }
}

@RequiresApi(33)
@Composable
private fun rememberNavRefraction(onFailure: (String) -> Unit): RuntimeShader? {
    val shader = remember { runCatching { RuntimeShader(LiquidMaterialShader) }.getOrNull() }
    if (shader == null) LaunchedEffect(Unit) {
        onFailure("增强材质暂不可用，已使用基础外观。重开应用后可再次尝试。")
    }
    return shader
}

@RequiresApi(33)
private fun navRefractionEffect(shader: RuntimeShader, extent: IntSize, pad: Float,
    size: Size, radius: Float, edge: Float, amount: Float, magnification: Float, innerWidth: Float): RenderEffect {
    shader.setFloatUniform("resolution", extent.width.toFloat(), extent.height.toFloat())
    shader.setFloatUniform("circle", 0f, 0f, 0f, 0f)
    shader.setFloatUniform("bud", 0f, 0f, 0f, 0f)
    shader.setFloatUniform("pod", pad, pad, pad + size.width, pad + size.height)
    shader.setFloatUniform("cornerRadii", 0f, radius, 0f)
    shader.setFloatUniform("mergeRadius", 0f)
    shader.setFloatUniform("strokeWidth", 1f)
    shader.setFloatUniform("edgeWidth", edge)
    shader.setFloatUniform("refractionAmount", amount)
    shader.setFloatUniform("lensMagnification", magnification)
    shader.setFloatUniform("depthEffect", 0f)
    shader.setFloatUniform("dispersionAmount", 0f)
    shader.setFloatUniform("innerWidth", innerWidth)
    shader.setFloatUniform("sampled", 1f)
    shader.setFloatUniform("highlight", 0f) // Semantic rim colors are drawn above the lens.
    shader.setFloatUniform("shadowOffsetY", 0f)
    shader.setFloatUniform("shadowRadius", 1f)
    shader.setColorUniform("shadowColor", android.graphics.Color.TRANSPARENT)
    shader.setColorUniform("fillColor", android.graphics.Color.TRANSPARENT)
    shader.setColorUniform("tintColor", android.graphics.Color.TRANSPARENT)
    shader.setColorUniform("outlineColor", android.graphics.Color.TRANSPARENT)
    shader.setColorUniform("rimBright", android.graphics.Color.TRANSPARENT)
    shader.setColorUniform("rimDim", android.graphics.Color.TRANSPARENT)
    return RenderEffect.createRuntimeShaderEffect(shader, "content")
}
