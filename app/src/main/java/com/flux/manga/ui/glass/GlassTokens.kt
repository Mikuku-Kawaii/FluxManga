package com.flux.manga.ui.glass

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** Shared material roles, not an implementation of Apple's material. */
data class GlassPalette(
    val background: Color, val ink: Color, val muted: Color,
    val fill: Color, val tint: Color, val tintAlpha: Float,
    val foreground: Color, val selected: Color, val outline: Color,
)

object GlassTokens {
    const val SwitchCornerDp = 24f
    const val BlurRadiusDp = 8f
    const val FrostedBlurRadiusDp = 18f
    // Opt-in M5 starting values; device visual/performance acceptance remains pending.
    const val FusionRadiusDp = 12f
    const val ThresholdBlurDp = 6f
    const val ContourWidthDp = 1f
    const val RefractionEdgeDp = 20f
    const val RefractionAmountDp = 22f
    const val MaterialPaddingDp = 30f
    const val Saturation = 1.50f
    const val Brightness = 1.04f
    const val FrostedSaturation = 1.25f
    const val FrostedBrightness = 1.02f
    val Light = GlassPalette(
        WorldColors.LightBackground, WorldColors.LightInk, WorldColors.LightMuted,
        Color(0xFFFAFAFA).copy(alpha = .40f), WorldColors.Blue, .018f,
        WorldColors.LightInk, WorldColors.LightSelected, Color(0xFF0E1420).copy(alpha = .09f),
    )
    val Dark = GlassPalette(
        WorldColors.DarkBackground, WorldColors.DarkInk, WorldColors.DarkMuted,
        Color(0xFF141720).copy(alpha = .44f), WorldColors.Copper, .022f,
        WorldColors.DarkInk, WorldColors.DarkSelected, Color.White.copy(alpha = .15f),
    )
    internal fun opaqueFill(light: Boolean) = if (light) Color.White else Color(0xFF171A23)
    internal fun opaqueOutline(light: Boolean) = if (light) Color(0xFFD5DCE8) else Color(0xFF2D3344)

    const val CircleDamping = .70f
    const val PodDamping = .78f
    const val CircleStiffness = 380f
    const val PodStiffness = 420f
    const val WorldMorphDamping = .82f
    const val WorldMorphStiffness = 520f
    const val WorldRevealMillis = 520

    /** Only dock colors blend; page content remains owned by the committed world. */
    fun paletteAt(fraction: Float): GlassPalette {
        val p = fraction.coerceIn(0f, 1f)
        return GlassPalette(lerp(Light.background, Dark.background, p), lerp(Light.ink, Dark.ink, p),
            lerp(Light.muted, Dark.muted, p), lerp(Light.fill, Dark.fill, p), lerp(Light.tint, Dark.tint, p),
            Light.tintAlpha + (Dark.tintAlpha - Light.tintAlpha) * p,
            lerp(Light.foreground, Dark.foreground, p), lerp(Light.selected, Dark.selected, p),
            lerp(Light.outline, Dark.outline, p))
    }
}
