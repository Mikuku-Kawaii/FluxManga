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
    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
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
    val state by model.search.state.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    DisposableEffect(model, pages, lifecycle) {
        if (lifecycle == Lifecycle.State.RESUMED) {
            pages.visibleSearches.add(model)
            model.search.resume()
        }
        onDispose {
            pages.visibleSearches.remove(model)
            model.search.pause()
        }
    }
    val ready = configuration.status != DiscoveryStatus.LOADING && lifecycle == Lifecycle.State.RESUMED && model.search.sources.isNotEmpty()
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val feeds = remember(model) { model.search.sources.map { ResultFeed(it, it) } }
    var showSources by rememberSaveable { mutableStateOf(false) }
    var order by rememberSaveable { mutableStateOf(SearchResultOrder.MIXED) }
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
    LaunchedEffect(model, ready, initialQuery) {
        if (ready && model.search.state.value.query.isEmpty()) {
            val submitted = model.search.submit(initialQuery)
            if (submitted && recordAuthorSearch) pages.searchHistory().submit(model.historyScope, initialQuery)
        }
    }
    LaunchedEffect(model, order, ready, visibleIds) {
        if (order == SearchResultOrder.UPDATED && ready) {
            model.search.state.map { searchResultCards(visibleIds, it) }
                .distinctUntilChanged().collect { model.loadUpdateDates(it) }
        }
    }
    if (showSources) MixedSourceStatusDialog(model.search, state, feeds, sources, { showSources = false })
    BookResultsLayout { columns ->
        ReferenceRefreshColumn(refreshing = visibleState.busy, refresh = { visibleFeeds.filter { visibleState.results[it.id]?.unsupported != true }.forEach { model.search.refresh(it.id) } }, refreshEnabled = ready && state.query.isNotEmpty(), modifier = Modifier.fillMaxSize().imePadding().testTag("aggregate-search"), state = scroll,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item("heading") { SettingsHeading("搜索结果", initialQuery, back, actions = {
                ResultActionsMenu(sources = sources, sourceStatus = if (state.query.isNotEmpty()) ({ showSources = true }) else null,
                    help = "可选择全部来源或单个图源。综合排序保留各图源内的相关顺序，合并时轮换各源的位置。最近更新按已加载作品的已知更新时间排序，日期不明的作品排在后面。")
            }) }
            item("query") {
                if (configuration.status == DiscoveryStatus.LOADING) Text("正在读取图源配置…")
                else if (model.search.sources.isEmpty()) {
                    Text("当前没有启用可用图源")
                    TextButton(onClick = sources) { Text("前往图源管理") }
                }
                if (configuration.status == DiscoveryStatus.FAILED) {
                    Text("部分图源配置未能读取，其他结果仍可使用。")
                    TextButton(onClick = feedbackAttempt(retryConfiguration)) { Text("重试读取配置") }
                }
            }
            if (state.query.isNotEmpty()) item("results-heading") {
                Column {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        SearchResultOrder.entries.forEach { choice ->
                            SettingsFilterChip(selected = choice == order, onClick = {
                                if (choice != order) {
                                    order = choice
                                    scope.launch { scroll.scrollToItem(0) }
                                }
                            }, label = { Text(choice.label) }, modifier = Modifier.testTag("search-sort-${choice.name.lowercase()}"))
                        }
                        ResultSourceMenu(feeds, activeSource, selectSource)
                    }
                    MixedResultCount(cards.size)
                }
            }
            if (state.query.isNotEmpty() && (cards.isEmpty() || hasMixedFeedback(visibleState))) item("status") {
                if (cards.isNotEmpty()) CompactFeedFeedback(model.search, visibleState, visibleFeeds, sources, cancelSource = activeSource)
                else {
                    MixedRequestControls(model.search, visibleState, visibleFeeds, cancelSource = activeSource)
                    MixedResultEmpty(visibleFeeds, visibleState, cards.size, activeSource != null, { selectSource(null) }, "没有匹配作品")
                }
            }
            bookGridItems(cards, columns, { "${it.key.sourceId}:${it.key.mangaId}" }, warm = model.library::warmCover) { card ->
                val metadata = if (order == SearchResultOrder.UPDATED) dates[card.key]?.searchUpdateLabel() ?: "更新时间未知" else card.author
                DiscoveryGridBook(model.library, card, open, metadata)
            }
            item("more") { MixedPagination(model.search, visibleState, scroll, visibleFeeds) }
        }
    }
}
