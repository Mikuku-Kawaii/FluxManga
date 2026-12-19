package com.flux.manga.ui.pages

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shared reading surfaces follow the active world's Material palette. */
internal object ReadingSurfaceStyle {
    const val bookCoverRatio = 2f / 3f
    const val detailArtworkRatio = bookCoverRatio
    val stackedBookTitleGap = 7.dp
    val sideBookTitleGap = 14.dp
    val cardShape = RoundedCornerShape(16.dp)
    val coverShape = RoundedCornerShape(10.dp)
    val capsuleShape = RoundedCornerShape(50)
    val badgeShape = RoundedCornerShape(6.dp)
    val chipShape = RoundedCornerShape(10.dp)
    val actionButtonShape = RoundedCornerShape(14.dp)
    val badgeDarkSurface = Color(0xBA0E1016)
    val dark: Boolean @Composable get() = MaterialTheme.colorScheme.background.luminance() < .5f
    val pageTop: Color @Composable get() = MaterialTheme.colorScheme.background
    val card: Color @Composable get() = MaterialTheme.colorScheme.surface
    val muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val action: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
    val accentInk: Color @Composable get() = MaterialTheme.colorScheme.onPrimaryContainer
    val placeholderSurface: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
    val outline: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (dark) .55f else .65f)
    val searchOutline: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
    val coverOutline: Color @Composable get() = MaterialTheme.colorScheme.onSurface.copy(alpha = if (dark) .09f else .06f)
    val border: BorderStroke @Composable get() = BorderStroke(Dp.Hairline, outline)
    val bookTitle @Composable get() = MaterialTheme.typography.titleSmall.copy(
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = (-0.1).sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )
}

@Composable
internal fun Modifier.readingPageBackground(): Modifier {
    val colors = MaterialTheme.colorScheme
    val tint = colors.primary.copy(alpha = if (ReadingSurfaceStyle.dark) .05f else .03f)
    val height = with(LocalDensity.current) { 180.dp.toPx() }
    val wash = remember(tint, height) { Brush.verticalGradient(listOf(tint, Color.Transparent), endY = height) }
    return background(colors.background).drawBehind {
        drawRect(wash, size = Size(size.width, minOf(height, size.height)))
    }
}

/** The navigation host already paints the wash behind all of its pages. */
@Composable
internal fun Modifier.readingPageAmbientBackdrop(): Modifier = this

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun Modifier.readingCardShadow(shape: Shape = ReadingSurfaceStyle.cardShape): Modifier = this

@Composable
internal fun Modifier.readingPageBackdrop(): Modifier = background(ReadingSurfaceStyle.pageTop)

/** Replaces the old one-line slash summary; the detail page still owns all tag actions. */
@Composable
internal fun ReadingTagBadges(tags: List<String>, width: Dp) {
    val style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val visible = remember(tags, width, style, measurer, density) {
        var remaining = with(density) { width.roundToPx() }
        val padding = with(density) { 18.dp.roundToPx() }
        val gap = with(density) { 6.dp.roundToPx() }
        buildList {
            for (tag in tags.take(3)) {
                val pixels = measurer.measure(tag, style = style, maxLines = 1).size.width + padding
                if (isNotEmpty() && pixels + gap > remaining) break
                remaining -= pixels + if (isEmpty()) 0 else gap
                add(tag)
            }
        }
    }
    Row(Modifier.width(width).clearAndSetSemantics { contentDescription = tags.joinToString("、") },
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        visible.forEach { tag ->
            val ink = MaterialTheme.colorScheme.primary
            Text(tag, Modifier.background(ink.copy(alpha = .12f), ReadingSurfaceStyle.capsuleShape)
                .padding(horizontal = 9.dp, vertical = 3.dp), color = ink, style = style,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
