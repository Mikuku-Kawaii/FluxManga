package com.flux.manga.ui.pages

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.flux.manga.data.MangaCard
import com.flux.manga.data.isCopySource
import com.flux.manga.data.isPrivateComicSource
import com.flux.manga.ui.navigation.DiscoverySection
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class HomeUpdateInfo(val date: String = "", val chapter: String = "", val chapterCount: Long? = null)

private val homeEpisodePattern = Regex("(?:第\\s*)?(?:[0-9０-９]+(?:[.．][0-9０-９]+)?|[零〇一二两兩三四五六七八九十百千万萬]+)\\s*[话話]")
internal fun homeEpisodeLabel(raw: String?): String? = homeEpisodePattern.find(raw.orEmpty())?.value?.trim()
internal fun homeUpdateChapter(raw: String?, count: Long?): String? =
    homeEpisodeLabel(raw) ?: count?.takeIf { it >= 0 }?.let { "$it 话" }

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
        date.format(DateTimeFormatter.ofPattern("MM月dd日")) + suffix
    } catch (_: java.time.DateTimeException) { "日期未提供" }
}

@Composable
internal fun HomeDiscoveryRail(model: MixedDiscoveryModel, cards: List<MangaCard>, section: DiscoverySection,
    open: (String, String) -> Unit) {
    if (cards.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val updates = section == DiscoverySection.UPDATES
        // Restore the original three-column preview sizing and its narrow-screen / large-text layout.
        val fontScale = LocalDensity.current.fontScale
        val columns = when {
            fontScale >= 2f -> 1
            fontScale >= 1.5f || maxWidth < 300.dp -> 2
            else -> 3
        }
        val groups = cards.chunked(if (updates) 3 else columns)
        val pager = rememberPagerState { groups.size }
        val coverWidth = 72.dp.coerceAtMost(maxWidth * .32f)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HorizontalPager(state = pager, beyondViewportPageCount = 0, pageSpacing = 12.dp,
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth().testTag("home-rail-${section.name}"),
                key = { page -> groups[page].first().key.let { "${it.sourceId}:${it.mangaId}" } }) { page ->
                if (updates) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    groups[page].forEach { card -> key(card.key) {
                        Row(Modifier.fillMaxWidth().clickable(role = Role.Button,
                            onClickLabel = "查看《${card.title}》详情", onClick = { open(card.key.sourceId, card.key.mangaId) }),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ReadingSurfaceStyle.sideBookTitleGap)) {
                            Box(Modifier.width(coverWidth)) {
                                OnlineCover(model.library, card.key.sourceId, card.key.mangaId, fillWidth = true, coverUrl = card.coverUrl)
                            }
                            Column(Modifier.weight(1f).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(card.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                HomeUpdateMetadata(model, card)
                            }
                        }
                    } }
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    groups[page].forEach { card -> key(card.key) {
                        Column(Modifier.weight(1f)) { DiscoveryGridBook(model.library, card, open) }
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
internal fun HomeUpdateMetadata(model: MixedDiscoveryModel, card: MangaCard) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val version = model.updateVersions[card.key.sourceId] ?: 0
    LaunchedEffect(card.key, version, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.loadUpdate(card, version) }
    }
    val extra = model.updateInfo[card.key]
    val source = card.key.sourceId
    val dateSuffix = if (isCopySource(source) || com.flux.manga.data.isPublicBookSource(source) || isPrivateComicSource(source)) "更新" else "资料更新"
    Text(updateDate(card.updatedAt ?: extra?.date, dateSuffix), style = MaterialTheme.typography.bodySmall,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Normal, color = ReadingSurfaceStyle.muted)
    val chapter = homeUpdateChapter(card.latestChapter?.takeIf(String::isNotBlank) ?: extra?.chapter, extra?.chapterCount)
    if (chapter != null) Text("更新至 $chapter",
        style = MaterialTheme.typography.bodySmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Normal,
        color = ReadingSurfaceStyle.muted,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}
