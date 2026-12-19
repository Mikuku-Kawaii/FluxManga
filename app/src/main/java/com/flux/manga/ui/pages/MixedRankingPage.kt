package com.flux.manga.ui.pages

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.flux.manga.core.SourceContinuation
import com.flux.manga.data.*
import com.flux.manga.session.WorldSession
import kotlinx.coroutines.launch

internal class MixedRankingModel(private val app: Application, private val session: WorldSession) : ViewModel() {
    private val identity = session.identity.value
    private val repository = AggregateSearchRepository(app, session, null)
    private val selection = SourceSelection(app, identity.world)
    private val blacklist = TagBlacklistFilter(app, session)
    val library = OnlineLibrary(app, session)
    private val controllers = mutableMapOf<RankingPeriod, AggregateSearchController>()

    fun controller(period: RankingPeriod): AggregateSearchController = controllers.getOrPut(period) {
        val periodSources = rankingSources(identity.world, period).filter(selection::enabled)
        val snapshots = periodSources.associateWith {
            CatalogPageCache(app, session, "ranking:${period.name}:$it", source = it)
        }
        AggregateSearchController(
            viewModelScope,
            periodSources,
            { session.accepts(identity) },
            sourceIds = periodSources.associateWith { it },
            restore = { source, _ -> snapshots.getValue(source).feed("") },
            save = { source, _, state -> snapshots.getValue(source).saveFeed("", state) },
            refreshRestored = true,
        ) { source, _, page ->
            blacklist.apply(ContentRequests.run(source, ContentPriority.DETAIL) {
                repository.ranking(source, period, page)
            })
        }
    }

    fun start(period: RankingPeriod) {
        val current = controller(period)
        if (current.state.value.results.isEmpty()) current.submit("", allowEmpty = true)
        else current.resume()
    }

    fun pause() {
        controllers.values.forEach { it.pause() }
    }

    fun excludedSourceNames(period: RankingPeriod, komgaId: String?): List<String> =
        excludedRankingSources(identity.world, komgaId, period, selection::enabled).map(::discoverySourceName)
}

@Composable
internal fun MixedRankingPage(
    session: WorldSession,
    initialPeriod: RankingPeriod,
    back: () -> Unit,
    sources: () -> Unit,
    open: (String, String) -> Unit,
) {
    val app = LocalContext.current.applicationContext as Application
    val configuration = discoveryModel(session)
    val configState by configuration.state.collectAsStateWithLifecycle()
    val komgaId = DiscoverySource.KOMGA.id(configState)
    val selection = SourceSelection(app, session.identity.value.world).fingerprint()
    val pages = preloadedPages(session)
    val model = viewModel<MixedRankingModel>(
        key = "mixed-ranking:${session.identity.value}:$selection:${pages.revision.value}",
        factory = viewModelFactory { initializer { MixedRankingModel(app, session) } },
    )
    var period by rememberSaveable { mutableStateOf(initialPeriod) }
    val controller = remember(model, period) { model.controller(period) }
    val state by controller.state.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    DisposableEffect(model, pages, lifecycle, period) {
        if (lifecycle == Lifecycle.State.RESUMED) {
            pages.visibleRankings.add(model)
            model.start(period)
        }
        onDispose {
            pages.visibleRankings.remove(model)
            model.pause()
        }
    }

    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val feeds = remember(controller) { controller.sources.map { ResultFeed(it, it) } }
    var selectedSource by rememberSaveable { mutableStateOf<String?>(null) }
    var showSources by rememberSaveable { mutableStateOf(false) }
    val activeSource = selectedSource?.takeIf { source -> feeds.any { it.sourceId == source } }
    val visibleFeeds = remember(feeds, activeSource) { resultScope(feeds, activeSource) }
    val visibleIds = remember(visibleFeeds) { visibleFeeds.map { it.id } }
    val visibleState = remember(state, visibleIds, activeSource) {
        if (activeSource == null) state else state.copy(results = state.results.filterKeys { it in visibleIds })
    }
    val selectSource: (String?) -> Unit = { source ->
        if (source != activeSource) {
            selectedSource = source
            scope.launch { scroll.scrollToItem(0) }
        }
    }
    val rankedCards = remember(visibleIds, visibleState, period) {
        rankingResultCards(visibleIds, visibleState.results, currentRankingSeed(period))
    }
    val excluded = remember(model, period, komgaId) { model.excludedSourceNames(period, komgaId) }
    val statusNote = if (excluded.isEmpty()) null else {
        "当前周期不含以下已启用图源：" + excluded.joinToString("、")
    }

    if (showSources) {
        MixedSourceStatusDialog(controller, state, feeds, sources, { showSources = false }, note = statusNote)
    }
    if (hasMixedFeedback(visibleState)) {
        CompactFeedFeedback(controller, visibleState, visibleFeeds, sources, cancelSource = activeSource,
            onOpenStatus = { showSources = true })
    }

    BookResultsLayout(enabled = true) { columns ->
        val rowCount = (rankedCards.size + columns - 1) / columns
        val lastVisibleCardIndex by remember(rankedCards, columns) {
            derivedStateOf {
                val lastRow = scroll.layoutInfo.visibleItemsInfo
                    .mapNotNull { info -> (info.index - 3).takeIf { it in 0 until rowCount } }
                    .maxOrNull() ?: -1
                if (lastRow < 0) -1 else ((lastRow + 1) * columns - 1).coerceAtMost(rankedCards.lastIndex)
            }
        }
        visibleFeeds.forEach { feed ->
            key(controller, period, feed.id) {
                val result = visibleState.results[feed.id]
                val feedKind = SourceKind.of(feed.sourceId)
                val lastSourceIndex = remember(rankedCards, feed.sourceId) {
                    rankedCards.indexOfLast {
                        val cardSource = it.card.key.sourceId
                        cardSource == feed.sourceId || (feedKind != null && SourceKind.of(cardSource) == feedKind)
                    }
                }
                val nextCursor = result?.next
                val readyForMore = result != null && result.loaded && !result.busy &&
                    !result.unsupported && result.error == null && result.appendError == null &&
                    result.notice == null && nextCursor is SourceContinuation.Next &&
                    lifecycle == Lifecycle.State.RESUMED &&
                    lastVisibleCardIndex >= 0 &&
                    (lastSourceIndex < 0 || lastVisibleCardIndex >= (lastSourceIndex - columns * 2).coerceAtLeast(0))
                val requested = remember(controller, period, feed.id, result?.fetchedAt) { mutableStateOf<SourceContinuation?>(null) }
                LaunchedEffect(readyForMore, nextCursor) {
                    if (readyForMore && nextCursor != requested.value) {
                        requested.value = nextCursor
                        controller.more(feed.id)
                    }
                }
            }
        }
        ReferenceRefreshColumn(
            refreshing = visibleState.busy,
            refresh = {
                visibleFeeds.filter { visibleState.results[it.id]?.unsupported != true }.forEach { controller.refresh(it.id) }
            },
            refreshEnabled = lifecycle == Lifecycle.State.RESUMED && visibleFeeds.isNotEmpty(),
            modifier = Modifier.fillMaxSize().testTag("mixed-ranking-list"),
            state = scroll,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("heading") {
                SettingsHeading("热门榜单", "", back, actions = {
                    ResultActionsMenu(
                        sources = sources,
                        sourceStatus = { showSources = true },
                        help = "按原站日榜、周榜、月榜或总榜聚合展示；各图源按名次层对齐并每日轮换起始来源。仅请求支持当前周期的已启用图源。",
                    )
                })
            }
            item("period-tabs") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(RankingPeriod.entries, key = { it.name }) { choice ->
                        SettingsFilterChip(
                            selected = choice == period,
                            onClick = {
                                if (choice != period) {
                                    period = choice
                                    scope.launch { scroll.scrollToItem(0) }
                                }
                            },
                            label = { androidx.compose.material3.Text(choice.label) },
                        )
                    }
                }
            }
            item("filter") {
                if (feeds.isNotEmpty()) ResultSourceFilter(feeds, activeSource, rankedCards.size, selectSource)
                else MixedResultCount(0)
            }
            if (rankedCards.isEmpty()) item("empty") {
                if (feeds.isEmpty()) {
                    ReferenceEmptyState("当前已启用图源暂无${period.label}数据") {
                        if (excluded.isNotEmpty()) {
                            androidx.compose.material3.TextButton(onClick = { showSources = true }) {
                                androidx.compose.material3.Text("查看来源说明")
                            }
                        } else {
                            androidx.compose.material3.TextButton(onClick = sources) {
                                androidx.compose.material3.Text("前往图源管理")
                            }
                        }
                    }
                } else {
                    MixedResultEmpty(controller, visibleFeeds, visibleState, columns, activeSource != null,
                        { selectSource(null) }, "暂无榜单作品")
                }
            }
            bookGridItems(
                rankedCards,
                columns,
                { "${it.card.key.sourceId}:${it.card.key.mangaId}" },
                warm = { entry -> model.library.warmCover(entry.card) },
            ) { entry ->
                val card = entry.card
                val badge = if (activeSource == null) "${discoverySourceName(card.key.sourceId)} #${entry.rank}"
                else "#${entry.rank}"
                DiscoveryGridBook(
                    model.library,
                    card,
                    open,
                    metadata = card.author,
                    badgeText = badge,
                    badgeAccent = false,
                )
            }
            if (feeds.isNotEmpty()) item("more") {
                MixedPagination(controller, visibleState, scroll, visibleFeeds)
            }
        }
    }
}
