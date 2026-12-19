package com.flux.manga.ui.pages

import android.app.Application
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.*
import com.flux.manga.core.*
import com.flux.manga.data.*
import com.flux.manga.session.WorldSession
import com.flux.manga.ui.navigation.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject

internal class UnifiedTagsModel(app: Application, private val session: WorldSession, komgaId: String?) : ViewModel() {
    private val identity = session.identity.value
    private val komga = komgaId?.let { KomgaAccess(app, session, it) }
    private fun active() = identity.world == PrototypeWorld.SFW && session.accepts(identity)
    private var copyThemes: List<CopyTheme> = emptyList()
    private val mutable = MutableStateFlow<Map<String, SourceTagsState>>(emptyMap())
    val states = mutable.asStateFlow()
    private val selection = SourceSelection(app, identity.world)
    private var query = ""
    private val availableSources = (listOfNotNull(BaoziEndpoint.SOURCE_ID, CopyMangaEndpoint.SOURCE_ID, komgaId) + PublicWebSite.sources)
    private var enabledSources = availableSources.filter(selection::enabled)
    private val snapshots = availableSources
        .associateWith { CatalogPageCache(app, session, "tags:$it", includeBlacklist = false, source = it) }
    val directories get() = allDirectories.filterKeys { it in enabledSources }
    private val allDirectories = availableSources.associateWith { source ->
        SourceTagsController(viewModelScope, ::active, failureMessage = if (source == CopyMangaEndpoint.SOURCE_ID) ::copyMangaFailure else ::komgaFailure,
            restore = { query -> snapshots.getValue(source).decode(query) { json ->
                if (source == CopyMangaEndpoint.SOURCE_ID) {
                    val themes = json.getJSONArray("themes")
                    copyThemes = List(themes.length()) { index -> themes.getJSONObject(index).let { CopyTheme(it.getString("name"), it.getString("id")) } }
                }
                tagsState(json, query)
            } }, save = { state ->
                val json = tagsJson(state)
                if (source == CopyMangaEndpoint.SOURCE_ID) {
                    val themes = JSONArray()
                    copyThemes.forEach { themes.put(JSONObject().put("name", it.name).put("id", it.pathWord)) }
                    json.put("themes", themes)
                }
                snapshots.getValue(source).write(json, state.query)
            }) { query, page ->
            when (source) {
                BaoziEndpoint.SOURCE_ID -> SourceTagList(BaoziCategories.tags.keys.filter { it.contains(query, true) }, SourceContinuation.End)
                CopyMangaEndpoint.SOURCE_ID -> {
                    val themes = withContext(Dispatchers.IO) { session.copyMangaSources.client().themes() }
                    currentCoroutineContext().ensureActive()
                    if (!active()) throw CancellationException()
                    copyThemes = themes
                    SourceTagList(themes.map { it.name }.distinct().filter { it.contains(query, true) }, SourceContinuation.End)
                }
                in PublicWebSite.sources -> SourceTagList(PublicWebSite.of(source)!!.tags.keys.filter { it.contains(query, true) }, SourceContinuation.End)
                else -> requireNotNull(komga).client().tags(query, page)
            }
        }
    }
    init { allDirectories.forEach { (source, controller) -> viewModelScope.launch {
        controller.state.collect { result -> if (active() && source in enabledSources) mutable.value = states.value + (source to result) }
    } } }
    fun selectionChanged() {
        val previous = enabledSources
        enabledSources = availableSources.filter(selection::enabled)
        (previous - enabledSources.toSet()).forEach { allDirectories.getValue(it).leave() }
        mutable.value = states.value.filterKeys { it in enabledSources }
        (enabledSources - previous.toSet()).forEach { source ->
            val directory = allDirectories.getValue(source)
            if (directory.state.value.query != query) directory.search(query) else directory.start()
            mutable.value = states.value + (source to directory.state.value)
        }
    }
    fun start() = directories.values.forEach { it.start() }
    fun leave() = directories.values.forEach { it.leave() }
    fun search(query: String) {
        this.query = query.trim()
        directories.values.forEach { it.search(this.query) }
    }
    fun targets(name: String): List<TagTarget> = directories.keys.flatMap { source ->
        if (states.value[source]?.tags?.contains(name) != true) emptyList()
        else if (source == CopyMangaEndpoint.SOURCE_ID) copyThemes.filter { it.name == name }.map { TagTarget(source, it.pathWord) }
        else listOf(TagTarget(source, name))
    }
}

@Composable
internal fun TagSourceFeedback(states: Map<String, SourceTagsState>, onOpenStatus: () -> Unit) {
    states.forEach { (source, result) -> key(source) {
        val error = result.error ?: result.appendError
        val message = error ?: result.notice
        ToastEffect(message?.let { "${discoverySourceName(source)}：$it" },
            if (error != null) NoticeTone.ERROR else NoticeTone.INFO, busy = result.busy,
            actionLabel = "查看来源", onAction = onOpenStatus)
    } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagTopicGrid(names: List<String>, open: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.5f) 1 else 2
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = columns,
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            names.forEach { name ->
                key(name) { Box(Modifier.weight(1f)) { TopicCard(name) { open(name) } } }
            }
            if (names.size % columns != 0) Spacer(Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagListHeading(matching: Boolean, count: Int, onOpenStatus: () -> Unit) {
    @Composable fun TitleAndCount() {
        Text(if (matching) "匹配标签" else "全部标签", Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge)
        Surface(shape = CircleShape, color = ReadingSurfaceStyle.action) {
            Text("$count", Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall, color = ReadingSurfaceStyle.muted)
        }
    }
    @Composable fun SourceStatus() {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 26.dp) {
            FilledTonalButton(onClick = onOpenStatus, modifier = Modifier.heightIn(min = 26.dp),
                shape = CircleShape, elevation = null, contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = ReadingSurfaceStyle.action,
                    contentColor = ReadingSurfaceStyle.muted)) {
                Text("来源状态", Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.35f) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                TitleAndCount()
                SourceStatus()
            }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TitleAndCount()
            Spacer(Modifier.weight(1f))
            SourceStatus()
        }
    }
}

@Composable
internal fun UnifiedTagsPage(session: WorldSession, configuration: DiscoveryState, bottomClearance: Dp, settings: () -> Unit,
    open: (String, List<TagTarget>) -> Unit, reportScroll: (LazyListState) -> Unit, switchError: String?, retryConfiguration: () -> Unit,
    openRankings: (RankingPeriod) -> Unit = {}) {
    val komgaId = DiscoverySource.KOMGA.id(configuration)
    val model = preloadedPages(session).tags(komgaId)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    LaunchedEffect(model, lifecycle, configuration.status) {
        if (lifecycle == Lifecycle.State.RESUMED && configuration.status != DiscoveryStatus.LOADING) model.start()
    }
    val states by model.states.collectAsStateWithLifecycle()
    val sources = model.directories.keys.toList()
    val names = remember(sources, states) {
        sources.flatMap { states[it]?.tags.orEmpty() }.distinct()
    }
    val busy = states.values.any { it.busy }
    val pending = configuration.status == DiscoveryStatus.LOADING ||
        sources.any { states[it]?.attempted != true }
    val errors = states.values.mapNotNull { it.error ?: it.appendError }.distinct()
    val refresh = {
        model.directories.values.forEach { it.refresh() }
        if (configuration.status == DiscoveryStatus.FAILED) retryConfiguration()
    }
    fun choose(name: String) = open(name, model.targets(name))
    var query by rememberSaveable { mutableStateOf("") }
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val submit = feedbackAttempt {
        if (configuration.status != DiscoveryStatus.LOADING) {
            keyboard?.hide(); focus.clearFocus()
            model.search(query); scope.launch { scroll.scrollToItem(0) }
        }
        Unit
    }
    var showStatus by rememberSaveable { mutableStateOf(false) }
    ToastEffect(switchError, NoticeTone.ERROR)
    if (configuration.status == DiscoveryStatus.FAILED) {
        ToastEffect("部分图源配置读取失败", NoticeTone.ERROR, busy = configuration.refreshing,
            actionLabel = "重试", onAction = retryConfiguration)
    }
    TagSourceFeedback(states) { showStatus = true }
    if (showStatus) ReferenceSheet(onDismissRequest = { showStatus = false }, title = { Text("标签来源") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (configuration.status == DiscoveryStatus.FAILED) {
                Text("部分图源配置读取失败", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = feedbackAttempt(retryConfiguration)) { Text("重试读取配置") }
            }
            if (sources.isEmpty()) Text("当前没有启用可用图源，请到图源管理打开开关")
            model.directories.forEach { (source, directory) ->
                val state = states[source] ?: SourceTagsState()
                Text(discoverySourceName(source), style = MaterialTheme.typography.titleMedium)
                val error = state.error ?: state.appendError
                Text(error ?: state.notice ?: when {
                    state.busy -> "正在读取标签…"
                    state.loaded -> "已读取 ${state.tags.size} 个标签"
                    else -> "尚未读取"
                }, color = if (error != null) MaterialTheme.colorScheme.error else ReadingSurfaceStyle.muted)
                if (state.busy) TextButton(directory::cancel) { Text("取消请求") }
                else if (error != null || state.notice != null) TextButton(onClick = feedbackAttempt({
                    if (state.appendError == null) directory.refresh() else directory.more()
                })) { Text("重试标签") }
            }
        } }, confirmButton = { TextButton({ showStatus = false }) { Text("关闭") } })
    SideEffect { reportScroll(scroll) }
    ReferenceRefreshColumn(refreshing = busy, refresh = refresh, refreshEnabled = configuration.status != DiscoveryStatus.LOADING,
        modifier = Modifier.fillMaxSize().testTag("list-TAGS"), state = scroll,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomClearance),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("heading") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DiscoveryHeading("tags-more", settings, "标签")
                ReferenceSearchField(query, { query = it.take(200) }, "查找标签",
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { submit() }),
                    modifier = Modifier.fillMaxWidth().testTag("source-tag-query"))
            }
        }
        if (query.isBlank()) item("rankings") {
            Box(Modifier.padding(top = 6.dp)) { TagRankingSection(openRankings) }
        }
        if (query.isBlank() && names.isNotEmpty()) item("topics") {
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("按题材探索", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                TagTopicGrid(featuredTags(names).take(4), ::choose)
            }
        }
        item("all-heading") {
            Box(Modifier.padding(top = 6.dp)) {
                TagListHeading(states.values.any { it.query.isNotBlank() }, names.size) { showStatus = true }
            }
        }
        when {
            names.isNotEmpty() -> tagPillItems(names, ::choose)
            busy || pending -> item("layout") { ReadTagPlaceholder() }
            errors.isNotEmpty() -> item("read-failure") { ReadFailure(errors.joinToString("\n"), refresh) }
            else -> item("empty") {
                ReferenceEmptyState(when {
                    sources.isEmpty() -> "当前没有启用可用图源，请到图源管理打开开关"
                    states.values.any { it.notice != null } -> "标签暂未载入，可查看来源并重试"
                    else -> "暂无匹配标签"
                })
            }
        }
        item("more") {
            states.forEach { (source, result) -> key(model, source, result.query) {
                AutomaticPagination(scroll, "more", result.next, result.loaded && !result.busy &&
                    result.error == null && result.appendError == null && result.notice == null &&
                    result.next is SourceContinuation.Next) { model.directories[source]?.more() }
            } }
            Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                if (busy && names.isNotEmpty()) RequestLoading()
            }
        }
    }
}
