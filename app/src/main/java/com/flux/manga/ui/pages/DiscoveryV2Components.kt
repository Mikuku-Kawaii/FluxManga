package com.flux.manga.ui.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flux.manga.R
import com.flux.manga.ui.LucideIcon

@Composable
internal fun DiscoverySearchGlyph() {
    LucideIcon(R.drawable.lucide_search, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun DiscoveryHeading(tag: String, settings: () -> Unit, title: String = "发现") {
    ReferencePageHeader(title) {
        ReferenceMoreButton("设置", tag, settings)
    }
}

@Composable
internal fun DiscoverySectionHeading(title: String, tag: String, actionLabel: String = "全部",
    actions: (@Composable () -> Unit)? = null, all: () -> Unit) {
    @Composable fun Actions() {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 38.dp) {
                actions?.invoke()
            }
            Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = all)
                .padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(actionLabel, color = ReadingSurfaceStyle.muted, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(2.dp))
                SettingsChevron(modifier = Modifier.size(15.dp))
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().testTag(tag)) {
        if (maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.5f) {
            Column(Modifier.fillMaxWidth()) {
                Text(title, Modifier.clickable(role = Role.Button, onClick = all)
                    .semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Box(Modifier.align(Alignment.End)) { Actions() }
            }
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, Modifier.weight(1f).clickable(role = Role.Button, onClick = all).semantics { heading() },
                style = MaterialTheme.typography.titleLarge)
            Actions()
        }
    }
}

/** Bounded home previews; the page owns vertical scroll, no nested vertical lazy layout. */
@Composable
internal fun <T> DiscoveryPreviewGrid(items: List<T>, identity: (T) -> String, maxColumns: Int = 3, content: @Composable (T) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fontScale = LocalDensity.current.fontScale
        val columns = when {
            fontScale >= 2f -> 1
            fontScale >= 1.5f -> (maxColumns - 1).coerceAtLeast(1)
            maxWidth < 300.dp -> (maxColumns - 1).coerceAtLeast(1)
            else -> maxColumns
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { entry -> key(identity(entry)) { Column(Modifier.weight(1f)) { content(entry) } } }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun TopicCard(name: String, open: () -> Unit) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 54.dp) {
        Surface(
            onClick = open,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = ReadingSurfaceStyle.card,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = ReadingSurfaceStyle.border,
        ) {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(name, style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.tagPillItems(names: List<String>, open: (String) -> Unit, keyPrefix: String = "tag-chunk") {
    val chunks = names.chunked(24)
    itemsIndexed(chunks, key = { index, chunk -> "$keyPrefix:$index:${chunk.first()}" }) { _, chunk ->
        TagPillFlow(chunk, open)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagPillFlow(names: List<String>, open: (String) -> Unit, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) {
        FlowRow(
            modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            names.forEach { name ->
                key(name) {
                    Surface(
                        onClick = { open(name) },
                        shape = RoundedCornerShape(20.dp),
                        color = ReadingSurfaceStyle.card,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = ReadingSurfaceStyle.border,
                    ) {
                        Box(
                            Modifier.heightIn(min = 40.dp).padding(horizontal = 16.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(name, style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagRankingSection(open: (com.flux.manga.data.RankingPeriod) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DiscoverySectionHeading("热门榜单", "open-rankings") {
            open(com.flux.manga.data.RankingPeriod.DAY)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth < 340.dp || LocalDensity.current.fontScale >= 1.4f) 2 else 4
            FlowRow(
                Modifier.fillMaxWidth(),
                maxItemsInEachRow = columns,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                com.flux.manga.data.RankingPeriod.entries.forEach { period ->
                    key(period) {
                        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 44.dp) {
                            Surface(
                                onClick = { open(period) },
                                modifier = Modifier.weight(1f).testTag("tag-ranking-${period.name.lowercase()}"),
                                shape = RoundedCornerShape(14.dp),
                                color = ReadingSurfaceStyle.card,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                border = ReadingSurfaceStyle.border,
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 8.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        period.label,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TagGridRow(names: List<String>, columns: Int, open: (String) -> Unit) {
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEach { name ->
            Surface(onClick = { open(name) }, modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp),
                shape = ReadingSurfaceStyle.chipShape, color = ReadingSurfaceStyle.action,
                contentColor = MaterialTheme.colorScheme.onSurface, border = null) {
                Box(Modifier.padding(horizontal = 6.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Text(name, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        repeat(columns - names.size) { Spacer(Modifier.weight(1f)) }
    }
}
