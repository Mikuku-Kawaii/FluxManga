package com.flux.manga.ui.glass

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.flux.manga.ui.navigation.PrototypeWorld

/** Gallery Daylight and Obsidian Nocturne share their swatches with the dock. */
object WorldColors {
    val LightBackground = Color(0xFFF7F8FA)
    val LightSurface = Color(0xFFEEF1F6)
    val Blue = Color(0xFF1D6BFF)
    val LightInk = Color(0xFF111318)
    val LightMuted = Color(0xFF646D7C)
    val LightSelected = Color(0xFFEAF1FF)
    val LightLine = Color(0xFFE6EBF3)
    val DarkBackground = Color(0xFF0B0D12)
    val DarkSurface = Color(0xFF1D212D)
    val Orange = Color(0xFFD97E34)
    val Copper = Color(0xFFEC9A52)
    val DarkInk = Color(0xFFF3F5F9)
    val DarkMuted = Color(0xFF8E97A8)
    val DarkSelected = Color(0xFF2B2118)
    val DarkLine = Color(0xFF252A38)

    private val lightAccentInk = Color(0xFF1557D6)
    private val darkAccentInk = Color(0xFFF6B87E)
    private val onCopper = Color(0xFF17120C)
    private val darkCard = Color(0xFF151821)

    private val light = lightColorScheme(
        primary = Blue, onPrimary = Color.White,
        primaryContainer = LightSelected, onPrimaryContainer = lightAccentInk,
        secondary = Blue, onSecondary = Color.White,
        secondaryContainer = LightSelected, onSecondaryContainer = lightAccentInk,
        tertiary = Blue, onTertiary = Color.White,
        tertiaryContainer = LightSelected, onTertiaryContainer = lightAccentInk,
        background = LightBackground, onBackground = LightInk,
        surface = Color.White, onSurface = LightInk,
        surfaceVariant = LightSurface, onSurfaceVariant = LightMuted,
        surfaceTint = Blue, surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFFAFBFD), surfaceContainer = LightSurface,
        surfaceContainerHigh = Color(0xFFE4E8F0), surfaceContainerHighest = Color(0xFFDAE0EC),
        outline = Color(0xFF8A93A3), outlineVariant = LightLine,
        inverseSurface = darkCard, inverseOnSurface = DarkInk,
        inversePrimary = Color(0xFF8AB4FF),
        error = Color(0xFFD9383A), onError = Color.White,
        errorContainer = Color(0xFFFDECEC), onErrorContainer = Color(0xFFA61F22),
    )
    private val dark = darkColorScheme(
        primary = Copper, onPrimary = onCopper,
        primaryContainer = DarkSelected, onPrimaryContainer = darkAccentInk,
        secondary = Copper, onSecondary = onCopper,
        secondaryContainer = DarkSelected, onSecondaryContainer = darkAccentInk,
        tertiary = Copper, onTertiary = onCopper,
        tertiaryContainer = DarkSelected, onTertiaryContainer = darkAccentInk,
        background = DarkBackground, onBackground = DarkInk,
        surface = darkCard, onSurface = DarkInk,
        surfaceVariant = DarkSurface, onSurfaceVariant = DarkMuted,
        surfaceTint = Copper, surfaceContainerLowest = DarkBackground,
        surfaceContainerLow = darkCard, surfaceContainer = DarkSurface,
        surfaceContainerHigh = Color(0xFF202430), surfaceContainerHighest = Color(0xFF282D3B),
        outline = Color(0xFF666E7E), outlineVariant = DarkLine,
        inverseSurface = LightBackground, inverseOnSurface = LightInk,
        inversePrimary = Color(0xFFB85C1C),
        error = Color(0xFFF26B6B), onError = Color(0xFF2B0B0D),
        errorContainer = Color(0xFF33191B), onErrorContainer = Color(0xFFFFB3B3),
    )

    fun scheme(world: PrototypeWorld) = if (world == PrototypeWorld.SFW) light else dark
}
