package com.flux.manga.ui.glass

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.flux.manga.ui.navigation.PrototypeWorld

/** Keys must be unique and stable. The caller owns selection and navigation. */
data class LiquidNavItem(
    val key: String,
    val label: String,
    val enabled: Boolean = true,
    // Extension buffer only: badges, long-press shortcuts and double-tap-to-top.
    // Do not store credentials, page images or session objects in this presentation metadata.
    val metadata: Map<String, Any> = emptyMap(),
)

/** Semantic roles mapped exclusively from the approved WorldColors / GlassTokens palette. */
@Immutable
data class LiquidGlassTokens(
    val glassSurfaceBase: Color,
    val glassSpecularRimBright: Color,
    val glassSpecularRimDim: Color,
    val activePillSurface: Color,
    val activePillBorderGlow: Color,
    val activeAmbientGlow: Color,
    val contentPrimaryActive: Color,
    val contentSecondaryMuted: Color,
    val contentSubtle: Color,
    val surfaceInverse: Color,
    val accentWarningBadge: Color,
) {
    companion object {
        fun forWorld(world: PrototypeWorld) = at(if (world == PrototypeWorld.SFW) 0f else 1f)

        /** Uses the existing world transition's progress; no second theme animation. */
        fun at(fraction: Float, frostedLens: Boolean = false): LiquidGlassTokens {
            val progress = fraction.coerceIn(0f, 1f)
            val palette = GlassTokens.paletteAt(progress)
            val active = lerp(WorldColors.Blue, WorldColors.Copper, progress)
            return LiquidGlassTokens(
                glassSurfaceBase = if (frostedLens) lerp(Color(0xFFFCFDFF),
                    Color(0xFF1A1E29), progress) else palette.fill,
                glassSpecularRimBright = if (frostedLens) lerp(Color.White.copy(alpha = .92f),
                    Color.White.copy(alpha = .12f), progress)
                else lerp(Color.White.copy(alpha = .90f), Color.White.copy(alpha = .38f), progress),
                glassSpecularRimDim = if (frostedLens) lerp(WorldColors.LightLine,
                    WorldColors.DarkLine, progress) else palette.outline,
                activePillSurface = if (frostedLens) lerp(WorldColors.LightSelected,
                    WorldColors.DarkSelected, progress)
                else lerp(Color.Black.copy(alpha = .08f), Color.White.copy(alpha = .12f), progress),
                activePillBorderGlow = lerp(Color.White.copy(alpha = .92f), Color.White.copy(alpha = .34f), progress),
                activeAmbientGlow = palette.tint.copy(alpha = .12f),
                contentPrimaryActive = active,
                contentSecondaryMuted = if (frostedLens) lerp(WorldColors.LightMuted,
                    WorldColors.DarkMuted, progress)
                else lerp(WorldColors.LightInk.copy(alpha = .84f),
                    WorldColors.DarkInk.copy(alpha = .86f), progress),
                contentSubtle = lerp(WorldColors.LightInk.copy(alpha = .42f),
                    WorldColors.DarkInk.copy(alpha = .45f), progress),
                surfaceInverse = lerp(WorldColors.DarkBackground, WorldColors.LightBackground, progress),
                accentWarningBadge = WorldColors.Copper,
            )
        }
    }
}
