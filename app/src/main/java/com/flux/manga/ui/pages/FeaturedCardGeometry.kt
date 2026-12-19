package com.flux.manga.ui.pages

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Reserve the final image bounds before a bitmap, placeholder or caption is composed. */
@Composable
internal fun FeaturedCardFrame(cover: @Composable BoxScope.() -> Unit,
    information: @Composable (Dp) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(14.dp)) {
        val coverWidth = minOf(104.dp, maxWidth * .31f)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.width(coverWidth).aspectRatio(ReadingSurfaceStyle.bookCoverRatio)
                .clip(ReadingSurfaceStyle.coverShape), content = cover)
            BoxWithConstraints(Modifier.weight(1f)) { information(maxWidth) }
        }
    }
}
