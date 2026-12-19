package com.flux.manga.ui.glass

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor

@Composable
internal fun ClassicNavPillIndicator(modifier: Modifier = Modifier, tokens: LiquidGlassTokens? = null,
    lowEffects: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    LiquidDropletPill(modifier, tokens ?: LiquidGlassTokens.at(0f), frostedLens = false,
        lowEffects = lowEffects, content = content)
}

internal fun pillRim(size: Size, tokens: LiquidGlassTokens, frostedLens: Boolean, lowEffects: Boolean): Brush {
    val bright = tokens.activePillBorderGlow
    if (lowEffects) return SolidColor(tokens.contentPrimaryActive.copy(alpha = .38f))
    return if (frostedLens) Brush.verticalGradient(
        0f to bright, .48f to bright.copy(alpha = bright.alpha * .42f), 1f to tokens.glassSpecularRimDim,
        endY = size.height)
    else Brush.linearGradient(
        0f to bright.copy(alpha = bright.alpha * .78f), .52f to tokens.glassSpecularRimDim,
        1f to bright.copy(alpha = bright.alpha * .40f), end = Offset(size.width, size.height))
}

internal fun classicOpticalRimBrush(size: Size) = Brush.linearGradient(
    0f to Color.White.copy(alpha = .68f), .30f to Color.White.copy(alpha = .55f),
    .50f to Color.White.copy(alpha = .16f), .80f to Color.White.copy(alpha = .38f),
    1f to Color.White.copy(alpha = .32f), start = Offset.Zero, end = Offset(size.width, size.height))
