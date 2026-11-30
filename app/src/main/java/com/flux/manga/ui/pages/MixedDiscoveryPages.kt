package com.flux.manga.ui.pages

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.flux.manga.core.*
import com.flux.manga.data.*
import com.flux.manga.session.WorldSession
import com.flux.manga.ui.navigation.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

internal class MixedDiscoveryModel(private val app: Application, private val session: WorldSession, komgaId: String?,
    private val section: DiscoverySection?, targets: List<TagTarget> = emptyList(), tagLabel: String = "", private val home: Boolean = false) : ViewModel() {
    private val identity = session.identity.value
    private val komga = komgaId?.let { KomgaAccess(app, session, it) }
    private val privateCatalog = if (identity.world == PrototypeWorld.NSFW) PrivateCatalog(app, session) else null
    val library = com.flux.manga.data.OnlineLibrary(app, session)
    private val selection = SourceSelection(app, identity.world)
    private var restrictHome = home && selection.copyHomeGeneralOnly()
    val featured = HomeFeaturedMetadata(app, session)
    private val blacklist = TagBlacklistFilter(app, session)
    val updateInfo = mutableStateMapOf<MangaKey, HomeUpdateInfo>()
    val updateVersions = mutableStateMapOf<String, Int>()
    private val updateLoaded = mutableMapOf<MangaKey, Int>()
    private val updateRequests = Semaphore(2)
    private val tagQueries = if (section == null) mixedTagQueries(
        aggregateSearchSources(identity.world, komgaId).filter(selection::enabled), tagLabel, targets) else emptyList()
    private val availableSources = if (section == null) tagQueries.indices.map { "tag:$it" } else (if (privateCatalog != null) when (section) {
        DiscoverySection.RECOMMENDATIONS -> listOf(JM_SOURCE, PrivateCatalog.PICA)
        DiscoverySection.UPDATES -> listOf(JM_SOURCE, PrivateCatalog.PICA, EH_SOURCE, PrivateCatalog.EX)
        else -> emptyList()
    } else when (section) {
        DiscoverySection.RECOMMENDATIONS -> listOf(CopyMangaEndpoint.SOURCE_ID, BaoziEndpoint.SOURCE_ID) + PublicWebSite.sources
        DiscoverySection.UPDATES -> listOfNotNull(komgaId, CopyMangaEndpoint.SOURCE_ID, BaoziEndpoint.SOURCE_ID) + PublicWebSite.sources
        else -> emptyList()
    })
    private val sources get() = if (section == null) availableSources else availableSources.filter(selection::enabled)
    val resultFeeds get() = sources.mapIndexed { index, id -> ResultFeed(id, if (section == null) tagQueries[index].target.sourceId else id) }
    // A bounded last-result slot per feed; query/target identity is checked inside its envelope.
    private fun snapshot(source: String) = CatalogPageCache(app, session,
        "${if (restrictHome && source == CopyMangaEndpoint.SOURCE_ID) "home-general-v2" else "mixed"}:${section?.name ?: "tag"}:$source",
        source = if (section == null) tagQueries[source.removePrefix("tag:").toInt()].target.sourceId else source)
    private val snapshots = availableSources.associateWith(::snapshot).toMutableMap()
    private val snapshotQuery = if (section != null) "" else tagQueries.joinToString("|", prefix = "mixed-tags-v2:") {
        val target = it.target
        "${target.sourceId.length}:${target.sourceId}${target.id.length}:${target.id}:${target.category}:${it.keyword}"
    }
    val feed = AggregateSearchController(viewModelScope, sources,
        { session.accepts(identity) },
        sourceIds = resultFeeds.associate { it.id to it.sourceId },
        restore = { source, _ -> snapshots.getValue(source).feed(snapshotQuery) },
        save = { source, _, state -> snapshots.getValue(source).saveFeed(snapshotQuery, state) },
        refreshRestored = section != null,
        alwaysRefreshRestored = section == DiscoverySection.RECOMMENDATIONS) { feedId, _, page ->
        val tagQuery = if (section == null) tagQueries[feedId.removePrefix("tag:").toInt()] else null
        val target = tagQuery?.target
        val source = target?.sourceId ?: feedId
        val result = ContentRequests.run(source, if (section == null) ContentPriority.DETAIL else ContentPriority.REFRESH) { withContext(Dispatchers.IO) {
            if (privateCatalog != null) privateCatalog.load(source, target?.id.orEmpty(), page, when {
                target != null -> if (target.category) "category" else "search"
                section == DiscoverySection.RECOMMENDATIONS -> "recommendations"
                else -> "updates"
            })
            else if (section == null) {
                val id = requireNotNull(target).id
                when (source) {
                    CopyMangaEndpoint.SOURCE_ID -> session.copyMangaSources.client().let {
                        if (tagQuery?.keyword == true) it.search(id, page) else it.themed(id, page)
                    }
                    BaoziEndpoint.SOURCE_ID -> session.baoziSources.client(app).source.let {
                        if (tagQuery?.keyword == true) it.search(id, page)
                        else it.search("", page, tag = BaoziCategories.tags.getValue(id))
                    }
                    in PublicWebSite.sources -> session.publicWebSources.client(source).let {
                        if (tagQuery?.keyword == true) it.search(id, page) else it.search("", page, tag = id)
                    }
                    else -> requireNotNull(komga).client().let {
                        if (tagQuery?.keyword == true) it.search(id, page) else it.tagged(id, page)
                    }
                }
            } else when (source) {
                CopyMangaEndpoint.SOURCE_ID -> session.copyMangaSources.client().let {
                    if (restrictHome) it.homeFeed(page, section == DiscoverySection.RECOMMENDATIONS)
                    else if (section == DiscoverySection.RECOMMENDATIONS) it.recommendations(page) else it.updates(page)
                }
                BaoziEndpoint.SOURCE_ID -> session.baoziSources.client(app).source.let {
                    if (section == DiscoverySection.RECOMMENDATIONS) it.recommendations(page)
                    else it.search("", page, updates = true)
                }
                in PublicWebSite.sources -> session.publicWebSources.client(source).let {
                    if (section == DiscoverySection.RECOMMENDATIONS) it.recommendations(page) else it.search("", page, updates = true)
                }
                else -> requireNotNull(komga).client().updates(page)
            }
        } }
        if (section == DiscoverySection.RECOMMENDATIONS && page == SourcePageRequest.Start) withContext(Dispatchers.Main.immediate) {
            if (session.accepts(identity)) featured.refresh(source)
        }
        if (section == DiscoverySection.UPDATES) withContext(Dispatchers.Main.immediate) {
            if (session.accepts(identity)) result.cards.map { it.key.sourceId }.distinct().forEach {
                updateVersions[it] = (updateVersions[it] ?: 0) + 1
            }
        }
        val filtered = blacklist.apply(result)
        filtered.copy(filterIncomplete = result.filterIncomplete || filtered.filterIncomplete)
    }
    fun selectionChanged(homePolicyOnly: Boolean = false) {
        if (section == null) return
        val previousPolicy = restrictHome
        restrictHome = home && selection.copyHomeGeneralOnly()
        if (homePolicyOnly && previousPolicy == restrictHome) return
        val changed = if (previousPolicy != restrictHome) setOf(CopyMangaEndpoint.SOURCE_ID) else emptySet()
        changed.forEach { snapshots[it] = snapshot(it) }
        feed.selectSources(sources, invalidate = changed)
    }

    /** Fill missing list metadata only for visible cards, using existing detail/directory contracts. */
    suspend fun loadUpdate(card: MangaCard, version: Int) {
        val source = card.key.sourceId
        if (updateLoaded[card.key] == version) return
        if (!isBaoziSource(source) && !isPicaSource(source) && !isJmSource(source) &&
            homeEpisodeLabel(card.latestChapter) != null && !card.updatedAt.isNullOrBlank()) return
        updateRequests.withPermit {
            if (!session.accepts(identity) || !session.state.value.foreground) return@withPermit
            val cache = CatalogPageCache(app, session, "home-update:${card.key.sourceId}:${card.key.mangaId}", includeBlacklist = false, source = card.key.sourceId)
            try {
                if (updateInfo[card.key] == null) cache.read()?.let {
                    updateInfo[card.key] = HomeUpdateInfo(it.optString("date"), it.optString("chapter"),
                        it.optLong("chapterCount", -1).takeIf { count -> count >= 0 })
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* A missing cache must not block the source read. */ }
            try {
                val value = ContentRequests.run(source, ContentPriority.REFRESH) { when {
                    isPublicBookSource(source) -> {
                        val book = publicBookSource(app, session, source).detail(card.key.mangaId)
                        HomeUpdateInfo(book.metadata.updatedAt.orEmpty(), book.chapters?.lastOrNull()?.title.orEmpty(),
                            book.chapters?.distinctBy { it.id }?.size?.toLong())
                    }
                    isPicaSource(source) || isJmSource(source) -> {
                        val result = requireNotNull(privateCatalog).update(card)
                        HomeUpdateInfo(result.date, result.chapter, result.chapterCount)
                    }
                    isEhSource(source) || isExSource(source) -> {
                        // The existing gallery reader exposes one chapter, regardless of image page count.
                        HomeUpdateInfo(card.updatedAt.orEmpty(), chapterCount = 1)
                    }
                    isCopySource(source) -> {
                        val client = copyMangaClient(session, source)
                        val book = client.homeBook(card.key.mangaId)
                        val count = book.groups?.takeIf { it.isNotEmpty() && it.all { group -> group.chapterCount != null } }
                            ?.sumOf { it.chapterCount!!.toLong() }
                            ?: homeChapterCount { client.allChapters(card.key.mangaId, it) }
                        HomeUpdateInfo(book.detail.metadata.updatedAt.orEmpty(), chapterCount = count)
                    }
                    else -> {
                        val client = KomgaAccess(app, session, source).client()
                        val key = SourceMangaKey(SourceWorld.SFW, source, card.key.mangaId)
                        HomeUpdateInfo(card.updatedAt.orEmpty(), chapterCount = homeChapterCount { client.chapters(key, it) })
                    }
                } }
                currentCoroutineContext().ensureActive()
                if (!session.accepts(identity) || !session.state.value.foreground || (updateVersions[card.key.sourceId] ?: 0) != version) return@withPermit
                updateInfo[card.key] = value
                updateLoaded[card.key] = version
                cache.write(JSONObject().put("date", value.date).put("chapter", value.chapter)
                    .put("chapterCount", value.chapterCount ?: JSONObject.NULL))
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                // Keep the readable card and any cached metadata; a feed refresh permits another attempt.
                if (session.accepts(identity)) updateLoaded[card.key] = version
            }
        }
    }
    private suspend fun homeChapterCount(load: suspend (SourcePageRequest) -> SourceChapterPage): Long {
        var request: SourcePageRequest = SourcePageRequest.Start
        val ids = mutableSetOf<String>()
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = load(request)
            page.total?.let { return it.toLong() }
            ids += page.items.map { it.id }
            request = (page.continuation as? SourceContinuation.Next)?.request ?: return ids.size.toLong()
        }
    }
    fun start() { if (feed.state.value.results.isEmpty()) feed.submit("", allowEmpty = true) else feed.resume() }
}

@Composable
internal fun mixedModel(session: WorldSession, komgaId: String?, section: DiscoverySection?, targets: List<TagTarget> = emptyList(), tagLabel: String = "", home: Boolean = false): MixedDiscoveryModel {
    val app = LocalContext.current.applicationContext as Application
    val selection = SourceSelection(app, session.identity.value.world).fingerprint()
    val pages = preloadedPages(session)
    val model: MixedDiscoveryModel = if (section != null) preloadedPages(session).mixed(komgaId, section, home)
    else viewModel(key = "mixed:$komgaId:$section:$targets:$tagLabel:$selection:${pages.revision.value}", factory = viewModelFactory {
        initializer { MixedDiscoveryModel(app, session, komgaId, section, targets, tagLabel) }
    })
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    DisposableEffect(model, lifecycle) {
        if (lifecycle == Lifecycle.State.RESUMED) model.start()
        onDispose { if (section == null) model.feed.leave() }
    }
    return model
}

@Composable
internal fun MixedFeedSummary(model: MixedDiscoveryModel, section: DiscoverySection, open: (String, String) -> Unit, sources: () -> Unit) {
    val state by model.feed.state.collectAsStateWithLifecycle()
    val cards = mixedCards(model.feed.sources, state.results)
    CompactFeedFeedback(model.feed, state, model.resultFeeds, sources, showAction = false)
    if (cards.isEmpty() && state.busy) ReadLayoutPlaceholder()
    if (cards.isEmpty() && !state.busy && state.results.values.any { it.error != null }) {
        ReadFailure(state.results.values.mapNotNull { it.error }.distinct().joinToString("\n")) {
            model.resultFeeds.filter { state.results[it.id]?.error != null }.forEach { model.feed.refresh(it.id) }
        }
    }
    if (cards.isEmpty() && !hasMixedFeedback(state)) Text(if (model.feed.sources.isEmpty()) "当前没有启用支持此栏目的图源" else "暂无作品", style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    key(section, cards.firstOrNull()?.key?.world) { HomeDiscoveryRail(model, cards, section, open) }
}

@Composable
internal fun MixedFeedPage(session: WorldSession, komgaId: String?, section: DiscoverySection, back: () -> Unit,
    sources: () -> Unit, open: (String, String) -> Unit, configurationError: Boolean = false, retryConfiguration: () -> Unit = {}) {
    val privateWorld = session.identity.value.world == PrototypeWorld.NSFW
    val help = if (privateWorld) "推荐来自 JM 和 PicACG，更新还包含 EH / EX。可按图源筛选，下拉刷新。"
    else if (section == DiscoverySection.RECOMMENDATIONS)
        "展示拷贝与包子的图源推荐，保留原站顺序。"
    else "展示拷贝、包子与 Komga 的更新，含作品资料更新。"
    MixedBookList(mixedModel(session, komgaId, section), section.title, back, sources, open, help, configurationError, retryConfiguration, grid = true)
}

@Composable
internal fun MixedTagBooksPage(session: WorldSession, route: UnifiedTagResults, back: () -> Unit,
    sources: () -> Unit, open: (String, String) -> Unit) {
    val configuration = discoveryModel(session)
    val state by configuration.state.collectAsStateWithLifecycle()
    val komgaId = if (session.identity.value.world == PrototypeWorld.NSFW) null else
        DiscoverySource.KOMGA.id(state) ?: route.targets.firstOrNull {
            !isCopySource(it.sourceId) && !isPublicBookSource(it.sourceId)
        }?.sourceId
    MixedBookList(mixedModel(session, komgaId, null, route.targets, route.label), route.label, back, sources, open,
        "汇总当前空间各图源的标签结果；不支持该标签的图源按名称搜索。",
        configurationError = state.status == DiscoveryStatus.FAILED, retryConfiguration = configuration::refresh,
        grid = true, allSources = true)
}

@Composable
private fun MixedBookList(model: MixedDiscoveryModel, title: String, back: () -> Unit, sources: () -> Unit,
    open: (String, String) -> Unit, help: String, configurationError: Boolean = false, retryConfiguration: () -> Unit = {}, grid: Boolean = false, allSources: Boolean = false) {
    val state by model.feed.state.collectAsStateWithLifecycle()
    val feeds = model.resultFeeds
    var selectedSource by rememberSaveable(feeds) { mutableStateOf<String?>(null) }
    var showSources by rememberSaveable { mutableStateOf(false) }
    val activeSource = selectedSource?.takeIf { source -> !allSources && feeds.any { it.sourceId == source } }
    val visibleFeeds = resultScope(feeds, activeSource)
    val cards = mixedCards(visibleFeeds.map { it.id }, state.results)
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val selectSource: (String?) -> Unit = { selectedSource = it; scope.launch { scroll.scrollToItem(0) } }
    if (showSources) MixedSourceStatusDialog(model.feed, state, feeds, sources, { showSources = false })
    BookResultsLayout(enabled = grid) { columns ->
        ReferenceRefreshColumn(refreshing = state.busy, refresh = { visibleFeeds.filter { state.results[it.id]?.unsupported != true }.forEach { model.feed.refresh(it.id) }; if (configurationError) retryConfiguration() }, refreshEnabled = true, modifier = Modifier.fillMaxSize().testTag("mixed-book-list"), state = scroll,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item("heading") { SettingsHeading(title, "", back, actions = {
                ResultActionsMenu(sources = sources, sourceStatus = { showSources = true },
                    help = if (allSources) help else "$help\n\n下拉刷新，滑到底部自动加载更多。数量为已加载作品。")
            }) }
            if (configurationError) item("configuration-error") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RequestFeedback("部分图源配置读取失败，其他作品仍可使用。", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = feedbackAttempt(retryConfiguration)) { Text("重试读取配置") }
            } }
            item("filter") {
                if (allSources) MixedResultCount(cards.size) else ResultSourceFilter(feeds, activeSource, cards.size, selectSource)
            }
            if (cards.isEmpty() || hasMixedFeedback(state)) item("status") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (cards.isNotEmpty()) CompactFeedFeedback(model.feed, state, feeds, sources)
                else {
                    MixedRequestControls(model.feed, state, feeds)
                    MixedResultEmpty(visibleFeeds, state, cards.size, activeSource != null, { selectSource(null) }, "暂无作品")
                }
            } }
            bookGridItems(cards, columns, { "${it.key.sourceId}:${it.key.mangaId}" }, warm = model.library::warmCover) {
                if (grid) DiscoveryGridBook(model.library, it, open) else DiscoveryFeedBook(model.library, it, open)
            }
            item("more") { MixedPagination(model.feed, state, scroll, visibleFeeds) }
        }
    }
}
