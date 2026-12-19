package com.flux.manga.ui.pages

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.flux.manga.data.HOME_SEARCH_HISTORY
import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.flux.manga.session.WorldSession
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
internal fun OnlineSearchInput(session: WorldSession, back: () -> Unit, sources: () -> Unit, results: (String) -> Unit) {
    val history = preloadedPages(session).searchHistory()
    var draft by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val feedback = LocalRequestFeedback.current
    val submit: (String) -> Unit = { value ->
        val term = value.trim().take(200)
        if (term.isNotEmpty() && lifecycle == Lifecycle.State.RESUMED) {
            feedback?.beginAttempt()
            draft = term
            keyboard?.hide()
            history.submit(HOME_SEARCH_HISTORY, term)
            results(term)
        }
    }
    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { SettingsHeading("搜索漫画", "", back) }
        item {
            ReferenceSubmitSearchField(draft, { draft = it.take(200) }, "搜索书名或作者", { submit(draft) },
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("aggregate-query"),
                submitEnabled = draft.isNotBlank(), actionModifier = Modifier.testTag("aggregate-submit"))
            LaunchedEffect(lifecycle) { if (lifecycle == Lifecycle.State.RESUMED) focus.requestFocus() }
        }
        item { SearchHistoryPanel(history, HOME_SEARCH_HISTORY, submit, sources) }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun AggregateSearchPage(session: WorldSession, configuration: DiscoveryState,
    back: () -> Unit, sources: () -> Unit, retryConfiguration: () -> Unit, open: (String, String) -> Unit,
    initialQuery: String, recordAuthorSearch: Boolean) {
    val app = LocalContext.current.applicationContext as Application
    val komgaId = DiscoverySource.KOMGA.id(configuration)
    val pages = preloadedPages(session)
    val model = viewModel<AggregateSearchModel>(key = "aggregate-search:${session.identity.value}:$komgaId:${pages.revision.value}:$initialQuery", factory = viewModelFactory {
        initializer { AggregateSearchModel(app, session, komgaId) }
    })
    var order by rememberSaveable { mutableStateOf(SearchResultOrder.MIXED) }
    val rankingPeriod = order.rankingPeriod
    val activeController = remember(model, rankingPeriod) { rankingPeriod?.let(model::rankedSearch) ?: model.search }
    val state by activeController.state.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    DisposableEffect(model, pages, lifecycle, activeController) {
        if (lifecycle == Lifecycle.State.RESUMED) {
            pages.visibleSearches.add(model)
            activeController.resume()
        }
        onDispose {
            pages.visibleSearches.remove(model)
            model.pause()
        }
    }
    val ready = configuration.status != DiscoveryStatus.LOADING && lifecycle == Lifecycle.State.RESUMED && model.search.sources.isNotEmpty()
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val feeds = remember(activeController) { activeController.sources.map { ResultFeed(it, it) } }
    var showSources by rememberSaveable { mutableStateOf(false) }
    var submittedQuery by rememberSaveable(initialQuery) { mutableStateOf(initialQuery) }
    var draft by rememberSaveable(initialQuery) { mutableStateOf(initialQuery) }
    var selectedSource by rememberSaveable { mutableStateOf<String?>(null) }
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
    val mixed = remember(visibleIds, visibleState) { searchResultCards(visibleIds, visibleState) }
    val listDates = remember(mixed, order) {
        if (order == SearchResultOrder.UPDATED) mixed.mapNotNull { card -> searchUpdateTime(card)?.let { card.key to it } }.toMap()
        else emptyMap()
    }
    val supplementalDates = if (order == SearchResultOrder.UPDATED) model.updateDates else emptyMap()
    val dates = remember(listDates, supplementalDates) { supplementalDates + listDates }
    val cards = remember(mixed, dates, order) {
        if (order == SearchResultOrder.UPDATED) mixed.sortedByDescending { dates[it.key] } else mixed
    }
    LaunchedEffect(model, ready, submittedQuery, activeController, rankingPeriod) {
        if (ready && submittedQuery.isNotBlank() && activeController.state.value.query != submittedQuery) {
            val submitted = activeController.submit(submittedQuery)
            if (submitted && rankingPeriod == null && recordAuthorSearch && submittedQuery == initialQuery) {
                pages.searchHistory().submit(model.historyScope, initialQuery)
            }
        }
    }
    LaunchedEffect(model, order, ready, visibleIds, submittedQuery) {
        if (order == SearchResultOrder.UPDATED && ready) {
            model.search.state.map { searchResultCards(visibleIds, it) }
                .distinctUntilChanged().collect { model.loadUpdateDates(submittedQuery, it) }
        }
    }
    val excludedSources = remember(model, rankingPeriod) { rankingPeriod?.let(model::unsupportedRankedSearchSources).orEmpty() }
    val statusNote = if (rankingPeriod != null && excludedSources.isNotEmpty()) {
        "以下已启用图源暂不支持按${rankingPeriod.label}排序搜索，已排除：" +
            excludedSources.joinToString("、", transform = ::discoverySourceName)
    } else null
    if (showSources) MixedSourceStatusDialog(activeController, state, feeds, sources, { showSources = false }, note = statusNote)
    if (configuration.status == DiscoveryStatus.FAILED) {
        ToastEffect("部分图源配置未能读取，其他结果仍可使用。", NoticeTone.ERROR, busy = configuration.refreshing,
            actionLabel = "重试", onAction = retryConfiguration)
    }
    if (state.query.isNotEmpty() && hasMixedFeedback(visibleState)) {
        CompactFeedFeedback(activeController, visibleState, visibleFeeds, sources, cancelSource = activeSource,
            onOpenStatus = { showSources = true })
    }
    val pendingQuery = state.query.isEmpty() && submittedQuery.isNotBlank() &&
        (configuration.status == DiscoveryStatus.LOADING || feeds.isNotEmpty())
    val showRankingEmpty = rankingPeriod != null && model.search.sources.isNotEmpty()
    BookResultsLayout(enabled = true) { columns ->
        ReferenceRefreshColumn(refreshing = visibleState.busy, refresh = {
            visibleFeeds.filter { visibleState.results[it.id]?.unsupported != true }.forEach { activeController.refresh(it.id) }
        }, refreshEnabled = ready && state.query.isNotEmpty() && visibleFeeds.isNotEmpty(),
            modifier = Modifier.fillMaxSize().imePadding().testTag("aggregate-search"), state = scroll,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("heading") { SettingsHeading("搜索结果", "", back, actions = {
                ResultActionsMenu(sources = sources, sourceStatus = if (state.query.isNotEmpty() || rankingPeriod != null) ({ showSources = true }) else null,
                    help = "可选择全部来源或单个图源。综合排序保留各图源内的相关顺序，合并时轮换各源的位置。最近更新按已加载作品的已知更新时间排序，日期不明的作品排在后面。日榜、周榜、月榜和总榜按原站对应周期对当前搜索结果排序，仅对支持对应排序的已启用图源生效。")
            }) }
            item("search-term") {
                ReferenceSubmitSearchField(draft, { draft = it.take(200) }, "搜索书名或作者", {
                    val term = draft.trim()
                    if (term.isNotEmpty() && ready) {
                        val triggered = activeController.submit(term)
                        if (triggered || (rankingPeriod != null && feeds.isEmpty() && term != submittedQuery)) {
                            submittedQuery = term
                            draft = term
                            pages.searchHistory().submit(HOME_SEARCH_HISTORY, term)
                            scope.launch { scroll.scrollToItem(0) }
                        }
                    }
                }, submitEnabled = ready && draft.isNotBlank(), modifier = Modifier.testTag("results-query"))
            }
            if (configuration.status != DiscoveryStatus.LOADING && model.search.sources.isEmpty()) item("no-sources") {
                Text("当前没有启用可用图源")
                TextButton(onClick = sources) { Text("前往图源管理") }
            }
            if (state.query.isNotEmpty() || pendingQuery || showRankingEmpty) item("results-heading") {
                @Composable fun Filters() {
                    Box {
                        var sorting by remember { mutableStateOf(false) }
                        MenuTrigger(order.label, sorting, { sorting = true }, Modifier.testTag("search-sort"))
                        PageMenu(sorting, { sorting = false }) {
                            SearchResultOrder.entries.forEach { choice ->
                                PageMenuItem(text = { Text(choice.label) }, checked = choice == order,
                                    modifier = Modifier.testTag("search-sort-${choice.name.lowercase()}"), onClick = {
                                        sorting = false
                                        if (choice != order) {
                                            order = choice
                                            scope.launch { scroll.scrollToItem(0) }
                                        }
                                    })
                            }
                        }
                    }
                    ResultSourceMenu(feeds, activeSource, selectSource)
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth < 360.dp || LocalDensity.current.fontScale >= 1.35f) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            MixedResultCount(cards.size)
                            FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                                verticalArrangement = Arrangement.spacedBy(4.dp)) { Filters() }
                        }
                    } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MixedResultCount(cards.size)
                        Spacer(Modifier.weight(1f))
                        Filters()
                    }
                }
            }
            if (cards.isEmpty() && (state.query.isNotEmpty() || pendingQuery || showRankingEmpty)) item("empty") {
                if (pendingQuery) ReadLayoutPlaceholder(detail = false, columns = columns)
                else if (rankingPeriod != null && feeds.isEmpty()) {
                    ReferenceEmptyState("当前已启用的图源暂不支持按${rankingPeriod.label}排序搜索，可切换综合排序") {
                        TextButton(onClick = { order = SearchResultOrder.MIXED }) { Text("切换综合排序") }
                        if (excludedSources.isNotEmpty()) {
                            TextButton(onClick = { showSources = true }) { Text("查看来源说明") }
                        }
                    }
                } else MixedResultEmpty(activeController, visibleFeeds, visibleState, columns, activeSource != null,
                    { selectSource(null) }, "没有匹配作品")
            }
            bookGridItems(cards, columns, { "${it.key.sourceId}:${it.key.mangaId}" }, warm = model.library::warmCover) { card ->
                val metadata = listOfNotNull(homeUpdateChapter(card.latestChapter, null),
                    (dates[card.key] ?: searchUpdateTime(card))?.searchUpdateLabel()).joinToString(" · ").ifBlank { card.author }
                BookResultCard(card.title, { open(card.key.sourceId, card.key.mangaId) },
                    metadata = metadata, badgeText = discoverySourceName(card.key.sourceId), badgeAccent = false,
                    highlightMetadata = !card.latestChapter.isNullOrBlank()) {
                    OnlineCover(model.library, card.key.sourceId, card.key.mangaId, fillWidth = true, coverUrl = card.coverUrl)
                }
            }
            if ((state.query.isNotEmpty() || pendingQuery) && visibleFeeds.isNotEmpty()) item("more") {
                MixedPagination(activeController, visibleState, scroll, visibleFeeds)
            }
        }
    }
}
