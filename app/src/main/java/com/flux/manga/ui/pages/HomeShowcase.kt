package com.flux.manga.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flux.manga.data.*
import com.flux.manga.session.WorldSession
import com.flux.manga.ui.navigation.DiscoverySection
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

@Composable
internal fun DiscoveryHomeShowcase(session: WorldSession, configuration: SourceDiscoveryModel, state: DiscoveryState,
    bottom: Dp, search: () -> Unit, sources: () -> Unit, settings: () -> Unit, switchError: String?,
    section: (DiscoverySection) -> Unit, open: (String, String) -> Unit, reportScroll: (LazyListState) -> Unit) {
    val recommendations = mixedModel(session, null, DiscoverySection.RECOMMENDATIONS, home = true)
    val recommendationState by recommendations.feed.state.collectAsStateWithLifecycle()
    val scroll = rememberLazyListState()
    val incomingRecommended = mixedCards(recommendations.feed.sources, recommendationState.results)
    val updates = if (state.status != DiscoveryStatus.LOADING) mixedModel(session, state.sourceId, DiscoverySection.UPDATES, home = true) else null
    val updateState = updates?.feed?.state?.collectAsStateWithLifecycle()?.value
    val incomingUpdated = if (updates != null && updateState != null) mixedCards(updates.feed.sources, updateState.results) else emptyList()
    val recommended = stableHomeCards(recommendations, incomingRecommended, scroll.isScrollInProgress)
    val updated = stableHomeCards(updates, incomingUpdated, scroll.isScrollInProgress)
    val featured = recommended.take(5)
    val remaining = recommended.drop(featured.size).take(9)
    val refreshScope = rememberCoroutineScope()
    var refreshing by remember(recommendations) { mutableStateOf(false) }
    SideEffect { reportScroll(scroll) }
    ToastEffect(switchError, NoticeTone.ERROR)
    if (state.status == DiscoveryStatus.FAILED) {
        ToastEffect("图源配置读取失败", NoticeTone.ERROR, busy = state.refreshing,
            actionLabel = "重试", onAction = configuration::refresh)
    }
    HomeFeedFeedback(recommendations, recommendationState, "图源推荐", sources)
    if (updates != null && updateState != null) HomeFeedFeedback(updates, updateState, "最近更新", sources)
    val recommendationsPending = recommendationState.busy || recommendationState.pending(recommendations.resultFeeds)
    val updatesPending = updates == null || updateState == null || updateState.busy || updateState.pending(updates.resultFeeds)
    BookResultsLayout { columns ->
        ReferenceRefreshColumn(state = scroll, refreshing = refreshing,
            refresh = {
                refreshing = true
                refreshScope.launch {
                    try {
                        configuration.refresh()
                        listOfNotNull(recommendations, updates).flatMap { model ->
                            model.feed.sources.mapNotNull { model.feed.refreshNow(it) }
                        }.joinAll()
                    } finally { refreshing = false }
                }
            }, modifier = Modifier.fillMaxSize().readingPageAmbientBackdrop().testTag("discovery-home"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item("heading") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DiscoveryHeading("home-more", settings, "首页")
                    ReferenceSearchEntry("搜索书名或作者", search, Modifier.testTag("open-search"))
                }
            }
            item("featured") {
                Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DiscoverySectionHeading("图源推荐", "open-recommendations-status", actions = {
                        CompactFeedAction(recommendations.feed, recommendationState, recommendations.resultFeeds, sources)
                    }) { section(DiscoverySection.RECOMMENDATIONS) }
                    if (featured.isNotEmpty() || recommendationsPending) {
                        HomeFeaturedPager(session, recommendations, featured, open)
                    } else HomeFeedEmpty(recommendations, recommendationState)
                }
            }
            item("updates") {
                Box(Modifier.padding(top = 14.dp)) {
                    DiscoverySectionHeading("最近更新", "open-source-updates-status", actions = {
                        if (updates != null && updateState != null) {
                            CompactFeedAction(updates.feed, updateState, updates.resultFeeds, sources)
                        }
                    }) { section(DiscoverySection.UPDATES) }
                }
            }
            if (updated.isEmpty()) item("updates-empty") {
                if (updatesPending) ReadLayoutPlaceholder(detail = false, columns = columns)
                else HomeFeedEmpty(updates, updateState)
            } else if (updates != null) {
                bookGridItems(updated.take(6), columns, { "update:${it.key.sourceId}:${it.key.mangaId}" },
                    warm = updates.library::warmCover) { card -> HomeUpdateGridBook(updates, card, open) }
            }
            if (remaining.isNotEmpty()) {
                item("more") {
                    Box(Modifier.padding(top = 14.dp)) {
                        DiscoverySectionHeading("更多推荐", "home-more-recommendations") { section(DiscoverySection.RECOMMENDATIONS) }
                    }
                }
                bookGridItems(remaining, columns, { "recommended:${it.key.sourceId}:${it.key.mangaId}" },
                    warm = recommendations.library::warmCover) { DiscoveryGridBook(recommendations.library, it, open) }
            }
        }
    }
}

@Composable
private fun HomeFeedFeedback(model: MixedDiscoveryModel, state: AggregateSearchState, title: String, sources: () -> Unit) {
    var showStatus by remember(model) { mutableStateOf(false) }
    if (showStatus) MixedSourceStatusDialog(model.feed, state, model.resultFeeds, sources, { showStatus = false })
    val issues = state.results.values.filter { it.hasIssue }
    if (issues.isEmpty()) return
    val reason = if (issues.size == 1) issues.single().let { it.error ?: it.appendError ?: it.notice ?: "来源暂不支持" }
        else "${issues.size} 个图源需要查看"
    ToastEffect("$title · $reason", if (state.failures > 0) NoticeTone.ERROR else NoticeTone.INFO,
        busy = state.busy, actionLabel = "查看", onAction = { showStatus = true })
}

@Composable
private fun HomeFeedEmpty(model: MixedDiscoveryModel, state: AggregateSearchState) {
    Text(when {
        model.feed.sources.isEmpty() -> "暂无可用图源"
        hasMixedFeedback(state) -> "暂无可显示的作品，请查看来源状态"
        else -> "暂无作品"
    }, style = MaterialTheme.typography.bodyMedium, color = ReadingSurfaceStyle.muted)
}

private const val featuredLargeTextScale = 1.3f
private val featuredCoverShape = RoundedCornerShape(12.dp)

@Composable
private fun HomeFeaturedFrame(modifier: Modifier, cover: @Composable () -> Unit, content: @Composable ColumnScope.(Dp) -> Unit) {
    val height = if (LocalDensity.current.fontScale >= featuredLargeTextScale) Modifier.heightIn(min = 190.dp) else Modifier.height(190.dp)
    val coverWidth = 110.dp
    val tint = MaterialTheme.colorScheme.primary.copy(alpha = if (ReadingSurfaceStyle.dark) .06f else .025f)
    val wash = remember(tint) { Brush.verticalGradient(listOf(tint, Color.Transparent)) }
    Surface(Modifier.fillMaxWidth().then(height),
        shape = ReadingSurfaceStyle.cardShape, color = ReadingSurfaceStyle.card,
        contentColor = MaterialTheme.colorScheme.onSurface, border = ReadingSurfaceStyle.border) {
        Row(modifier.fillMaxWidth().background(wash).padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ReadingSurfaceStyle.sideBookTitleGap)) {
            Box(Modifier.width(coverWidth).aspectRatio(ReadingSurfaceStyle.bookCoverRatio)
                .clip(featuredCoverShape)) { cover() }
            BoxWithConstraints(Modifier.weight(1f)) {
                val textWidth = maxWidth
                Column(Modifier.fillMaxHeight().heightIn(min = coverWidth / ReadingSurfaceStyle.bookCoverRatio),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) { content(textWidth) }
            }
        }
    }
}

@Composable
private fun HomeFeaturedPlaceholder() {
    HomeFeaturedFrame(Modifier.semantics { contentDescription = "正在加载图源推荐" },
        cover = { ReadPlaceholder(Modifier.fillMaxSize(), featuredCoverShape) }) {
        ReadPlaceholder(Modifier.width(58.dp).height(20.dp), RoundedCornerShape(6.dp))
        ReadPlaceholder(Modifier.fillMaxWidth(.92f).height(23.dp))
        ReadPlaceholder(Modifier.fillMaxWidth(.55f).height(17.dp))
        ReadPlaceholder(Modifier.fillMaxWidth(.72f).height(22.dp), ReadingSurfaceStyle.capsuleShape)
        Spacer(Modifier.weight(1f, fill = true))
        ReadPlaceholder(Modifier.fillMaxWidth(.8f).height(15.dp))
    }
}

@Composable
private fun HomeFeaturedPager(session: WorldSession, model: MixedDiscoveryModel, cards: List<MangaCard>, open: (String, String) -> Unit) {
    val pager = rememberPagerState { cards.size }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (cards.isEmpty()) HomeFeaturedPlaceholder()
        else HorizontalPager(pager, pageSpacing = 10.dp, verticalAlignment = Alignment.Top,
            contentPadding = PaddingValues(end = if (cards.size > 1) 18.dp else 0.dp),
            key = { cards[it].key.let { key -> "${key.sourceId}:${key.mangaId}" } }) { page ->
            HomeFeaturedBook(session, model, cards[page], page == pager.currentPage, open)
        }
        if (cards.size > 1) PagerDots(pager.currentPage, cards.size, Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
internal fun PagerDots(current: Int, count: Int, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { page ->
            Box(Modifier.size(width = if (page == current) 18.dp else 5.dp, height = 5.dp)
                .background(if (page == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ReadingSurfaceStyle.capsuleShape))
        }
    }
}

@Composable
private fun HomeFeaturedBook(session: WorldSession, model: MixedDiscoveryModel, card: MangaCard, visible: Boolean, open: (String, String) -> Unit) {
    val identity by session.identity.collectAsStateWithLifecycle()
    val visibility by session.state.collectAsStateWithLifecycle()
    val metadata = model.featured
    val revision = metadata.revision
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    LaunchedEffect(metadata, identity, card.key, visible, visibility.foreground, visibility.visibilityEpoch, revision, lifecycle) {
        if (visible && visibility.foreground && lifecycle == Lifecycle.State.RESUMED) metadata.load(card)
    }
    val loaded = metadata.books[card.key]
    val information = loaded?.info
    val error = metadata.errors[card.key]
    val tags = information?.tags.orEmpty().ifEmpty { card.sourceTags.orEmpty() }
        .map(String::trim).filter(String::isNotEmpty)
    val chapter = homeUpdateChapter(card.latestChapter, loaded?.chapters)
    val updated = card.updatedAt?.takeIf(String::isNotBlank) ?: information?.takeIf { it.contentUpdated }?.updated
    val date = updated?.takeIf(String::isNotBlank)?.let { updateDate(it, " 更新") }?.takeUnless { it == "日期未提供" }
    if (error != null && visible) {
        ToastEffect(error, NoticeTone.ERROR, actionLabel = "重试", onAction = { metadata.retry(card.key) })
    }
    HomeFeaturedFrame(Modifier.clickable(role = Role.Button, onClickLabel = "查看《${card.title}》详情") {
        open(card.key.sourceId, card.key.mangaId)
    }, cover = {
        OnlineCover(model.library, card.key.sourceId, card.key.mangaId, fillWidth = true, integrated = true, coverUrl = card.coverUrl)
    }) { width ->
        val author = information?.author?.takeIf(String::isNotBlank) ?: card.author
        val byline = listOfNotNull(author.takeIf(String::isNotBlank), information?.status?.takeIf(String::isNotBlank))
            .joinToString(" · ")
        val summary = information?.summary
        val hasUpdate = chapter != null || date != null
        // Reserve the update line before measuring a long title in a fixed-height card with tags.
        val fitTitle = hasUpdate && tags.isNotEmpty() && LocalDensity.current.fontScale < featuredLargeTextScale
        Column(if (fitTitle) Modifier.weight(1f) else Modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(discoverySourceName(card.key.sourceId),
                Modifier.background(ReadingSurfaceStyle.action, RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                color = ReadingSurfaceStyle.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(card.title, if (fitTitle) Modifier.weight(1f, fill = false) else Modifier,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.5.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (byline.isNotBlank()) Text(byline, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = ReadingSurfaceStyle.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (tags.isNotEmpty()) ReadingTagBadges(tags, width)
            else if (!hasUpdate && !summary.isNullOrBlank()) {
                Text(summary, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp), color = ReadingSurfaceStyle.muted,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (hasUpdate) {
            if (!fitTitle) Spacer(Modifier.weight(1f, fill = true))
            BookMetadataLine(listOfNotNull(chapter?.let { "更新至 $it" }, date).joinToString(" · "), highlighted = true)
        }
    }
}

/** Defer list replacement until scrolling settles; live item keys keep the visible anchor. */
@Composable
private fun stableHomeCards(owner: Any?, incoming: List<MangaCard>, scrolling: Boolean): List<MangaCard> {
    var shown by remember(owner) { mutableStateOf(incoming) }
    LaunchedEffect(owner, incoming, scrolling) { if (!scrolling) shown = incoming }
    return if (scrolling) shown else incoming
}
