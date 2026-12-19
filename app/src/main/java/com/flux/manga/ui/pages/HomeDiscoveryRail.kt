package com.flux.manga.ui.pages

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.flux.manga.data.MangaCard
import com.flux.manga.ui.navigation.DiscoverySection
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class HomeUpdateInfo(val date: String = "", val chapter: String = "", val chapterCount: Long? = null)

internal fun homeEpisodeLabel(raw: String?): String? = raw?.takeIf(String::isNotBlank)?.let(::sourceChapterLabel)

internal fun homeUpdateChapter(raw: String?, count: Long?): String? =
    homeEpisodeLabel(raw) ?: count?.takeIf { it > 0 }?.let { "${it}话" }

internal fun updateDate(raw: String?, suffix: String): String {
    val text = raw.orEmpty().trim()
    val match = Regex("^(\\d{4})[-/年](\\d{1,2})[-/月](\\d{1,2})(?:日|(?=T|\\s|$))").find(text)
    return try {
        val date = when {
            match != null -> LocalDate.of(match.groupValues[1].toInt(), match.groupValues[2].toInt(), match.groupValues[3].toInt())
            text.matches(Regex("[0-9]{10}|[0-9]{13}")) ->
                (if (text.length == 10) Instant.ofEpochSecond(text.toLong()) else Instant.ofEpochMilli(text.toLong()))
                    .atZone(ZoneId.systemDefault()).toLocalDate()
            else -> return "日期未提供"
        }
        date.format(DateTimeFormatter.ISO_LOCAL_DATE) + suffix
    } catch (_: java.time.DateTimeException) { "日期未提供" }
}

@Composable
internal fun HomeDiscoveryRail(model: MixedDiscoveryModel, cards: List<MangaCard>, section: DiscoverySection,
    open: (String, String) -> Unit) {
    if (cards.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val updates = section == DiscoverySection.UPDATES
        val fontScale = LocalDensity.current.fontScale
        val columns = when {
            fontScale >= 2f -> 1
            fontScale >= 1.5f || maxWidth < 300.dp -> 2
            else -> 3
        }
        val groups = cards.chunked(columns)
        val pager = rememberPagerState { groups.size }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HorizontalPager(state = pager, beyondViewportPageCount = 0, pageSpacing = 12.dp,
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth().testTag("home-rail-${section.name}"),
                key = { page -> groups[page].first().key.let { "${it.sourceId}:${it.mangaId}" } }) { page ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    groups[page].forEach { card -> key(card.key) {
                        Column(Modifier.weight(1f)) {
                            if (updates) HomeUpdateGridBook(model, card, open)
                            else DiscoveryGridBook(model.library, card, open)
                        }
                    } }
                    repeat(columns - groups[page].size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (groups.size > 1) Text("${pager.currentPage + 1} / ${groups.size}", Modifier.align(Alignment.End),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun HomeUpdateGridBook(model: MixedDiscoveryModel, card: MangaCard, open: (String, String) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val version = model.updateVersions[card.key.sourceId] ?: 0
    LaunchedEffect(model, card.key, version, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.loadUpdate(card, version) }
    }
    val extra = model.updateInfo[card.key]
    val chapter = homeEpisodeLabel(card.latestChapter) ?: homeUpdateChapter(extra?.chapter, extra?.chapterCount)
    val rawDate = card.updatedAt?.takeIf(String::isNotBlank) ?: extra?.date
    val date = remember(rawDate) { updateDate(rawDate, "").takeUnless { it == "日期未提供" }?.let { LocalDate.parse(it) } }
    val today = LocalDate.now()
    val isToday = date == today
    val shortDate = when {
        date == null -> null
        isToday -> "今天"
        date == today.minusDays(1) -> "昨天"
        date.year == today.year -> "${date.monthValue}-${date.dayOfMonth}"
        else -> date.toString()
    }
    val metadata = listOfNotNull(chapter, shortDate).joinToString(" · ").ifBlank {
        card.author.ifBlank { discoverySourceName(card.key.sourceId) }
    }
    DiscoveryGridBook(model.library, card, open, metadata = metadata,
        highlightMetadata = isToday)
}
