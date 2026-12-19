package com.flux.manga.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.flux.manga.data.ContentPriority
import com.flux.manga.data.ContentPriorityContext
import com.flux.manga.data.MangaCard
import com.flux.manga.data.OnlineLibrary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** Keep the page's existing lazy scroll/state owner; only visible rows compose their covers. */
@Composable
internal fun BookResultsLayout(enabled: Boolean = true, content: @Composable (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = LocalDensity.current.fontScale
        val minimum = when {
            scale >= 2f -> 196f
            scale >= 1.35f -> 142f
            else -> 100f
        }
        val maximum = if (maxWidth < 600.dp) 3 else if (maxWidth < 840.dp) 4 else 6
        val columns = if (enabled) ((maxWidth.value - 32f + 10f) / (minimum + 10f)).toInt().coerceIn(1, maximum) else 1
        content(columns)
    }
}

@Composable
internal fun <T> PreloadBookCovers(books: List<T>, start: Int, count: Int, identity: (T) -> String, warm: suspend (T) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val load by rememberUpdatedState(warm)
    for (index in start until minOf(books.size, start + count)) {
        val book = books[index]
        key(identity(book)) {
            LaunchedEffect(owner, book) {
                owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    try { withContext(ContentPriorityContext(ContentPriority.PRELOAD)) { load(book) } }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { /* The visible card handles failure and retry. */ }
                }
            }
        }
    }
}

internal fun <T> LazyListScope.bookGridItems(books: List<T>, columns: Int, identity: (T) -> String,
    warm: (suspend (T) -> Unit)? = null,
    content: @Composable (T) -> Unit) {
    items((books.size + columns - 1) / columns, key = { "book-row:${identity(books[it * columns])}" }, contentType = { "book-row" }) { index ->
        val start = index * columns
        val row = books.subList(start, minOf(start + columns, books.size))
        if (warm != null) PreloadBookCovers(books, start + columns, columns, identity, warm)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { book -> key(identity(book)) {
                Column(Modifier.weight(1f)) { content(book) }
            } }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
internal fun CoverCornerBadge(
    text: String,
    accent: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = ReadingSurfaceStyle.badgeShape,
        color = if (accent) MaterialTheme.colorScheme.primary else ReadingSurfaceStyle.badgeDarkSurface,
        contentColor = if (accent) MaterialTheme.colorScheme.onPrimary else Color.White,
    ) {
        Text(
            text, Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            ),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

private val bookMetadataStyle
    @Composable get() = MaterialTheme.typography.bodySmall.copy(
        fontSize = 11.5.sp, lineHeight = 15.sp,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

@Composable
internal fun BookMetadataLine(text: String, highlighted: Boolean, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (highlighted) Spacer(Modifier.size(5.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        Text(
            text, Modifier.weight(1f, fill = false),
            style = bookMetadataStyle,
            color = if (highlighted) ReadingSurfaceStyle.accentInk else ReadingSurfaceStyle.muted,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun BookResultCard(
    title: String,
    open: () -> Unit,
    grid: Boolean = true,
    titleModifier: Modifier = Modifier,
    metadata: String = "",
    enabled: Boolean = true,
    badgeText: String? = null,
    badgeAccent: Boolean = false,
    highlightMetadata: Boolean = false,
    cover: @Composable () -> Unit,
) {
    val cardModifier = Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button,
        onClickLabel = "查看《$title》详情", onClick = open)
    if (!grid) {
        Column(cardModifier) {
            ReferenceBookSummary(cover = cover) {
                Text(title, titleModifier.fillMaxWidth(), style = ReadingSurfaceStyle.bookTitle,
                    color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (metadata.isNotBlank()) Text(metadata, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    } else Column(cardModifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth()) {
            cover()
            badgeText?.takeIf(String::isNotBlank)?.let { badge ->
                CoverCornerBadge(
                    badge, accent = badgeAccent,
                    modifier = Modifier.align(if (badgeAccent) Alignment.TopEnd else Alignment.TopStart).padding(5.dp),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, titleModifier.fillMaxWidth(), style = ReadingSurfaceStyle.bookTitle,
                color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (metadata.isNotBlank()) BookMetadataLine(metadata, highlightMetadata)
            else Spacer(Modifier.height(with(LocalDensity.current) { bookMetadataStyle.lineHeight.toDp() }))
        }
    }
}

@Composable
internal fun DiscoveryGridBook(
    library: OnlineLibrary,
    card: MangaCard,
    open: (String, String) -> Unit,
    metadata: String = card.author,
    showSourceBadge: Boolean = false,
    highlightMetadata: Boolean = false,
    badgeText: String? = if (showSourceBadge) discoverySourceName(card.key.sourceId) else null,
    badgeAccent: Boolean = false,
) {
    BookResultCard(
        card.title, { open(card.key.sourceId, card.key.mangaId) },
        metadata = metadata, badgeText = badgeText, badgeAccent = badgeAccent, highlightMetadata = highlightMetadata,
    ) {
        OnlineCover(library, card.key.sourceId, card.key.mangaId, fillWidth = true, coverUrl = card.coverUrl)
    }
}

/** A portrait and one flexible text column. Dates never compete with the title for width. */
@Composable
internal fun CatalogBookRow(library: OnlineLibrary, card: MangaCard, open: (String, String) -> Unit,
    compact: Boolean = false, metadata: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "查看《${card.title}》详情") {
            open(card.key.sourceId, card.key.mangaId)
        }.padding(vertical = if (compact) 8.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(if (compact) 56.dp else 68.dp)) {
                OnlineCover(library, card.key.sourceId, card.key.mangaId, fillWidth = true, coverUrl = card.coverUrl)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(card.title, style = ReadingSurfaceStyle.bookTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!compact) Text(listOf(discoverySourceName(card.key.sourceId), card.author)
                    .filter(String::isNotBlank).joinToString("  ·  "), style = MaterialTheme.typography.bodySmall,
                    color = ReadingSurfaceStyle.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                metadata()
            }
        }
        HorizontalDivider(Modifier.padding(start = if (compact) 70.dp else 82.dp), color = ReadingSurfaceStyle.outline)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BookUpdateLine(chapter: String?, date: String?) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        if (!chapter.isNullOrBlank()) Text("更新至 $chapter", style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.SansSerif, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!date.isNullOrBlank()) Text(date, style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.SansSerif, color = ReadingSurfaceStyle.muted)
    }
}
