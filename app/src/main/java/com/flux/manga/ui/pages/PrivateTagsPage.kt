package com.flux.manga.ui.pages

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.*
import com.flux.manga.core.*
import com.flux.manga.data.*
import com.flux.manga.session.WorldSession
import com.flux.manga.ui.navigation.TagTarget
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject

internal class PrivateTagsModel(app: Application, private val session: WorldSession) : ViewModel() {
    private val identity = session.identity.value
    private val catalog = PrivateCatalog(app, session)
    val selection = SourceSelection(app, identity.world)
    private val entries = mutableMapOf<String, List<PrivateCatalogTag>>()
    val states = MutableStateFlow<Map<String, SourceTagsState>>(emptyMap())
    private fun active() = session.accepts(identity) && session.state.value.foreground
    private val availableSources = listOf(JM_SOURCE, PrivateCatalog.PICA)
    private var enabledSources = availableSources.filter(selection::enabled)
    private val snapshots = availableSources.associateWith { CatalogPageCache(app, session, "tags:$it", includeBlacklist = false, source = it) }
    val directories get() = allDirectories.filterKeys { it in enabledSources }
    private val allDirectories = availableSources.associateWith { source ->
        SourceTagsController(viewModelScope, ::active,
            failureMessage = if (source == JM_SOURCE) ::jmFailure else ::picaFailure,
            restore = { query -> snapshots.getValue(source).decode(query) { json ->
                val rows = json.getJSONArray("entries")
                entries[source] = List(rows.length()) { index -> rows.getJSONObject(index).let {
                    PrivateCatalogTag(it.getString("name"), it.getString("query"), it.getBoolean("category"))
                } }
                tagsState(json, query)
            } }, save = { state ->
                val rows = JSONArray()
                entries[source].orEmpty().forEach { rows.put(JSONObject().put("name", it.name).put("query", it.query).put("category", it.category)) }
                snapshots.getValue(source).write(tagsJson(state).put("entries", rows), state.query)
            }) { _, _ ->
            val tags = withContext(Dispatchers.IO) { catalog.tags(source) }
            currentCoroutineContext().ensureActive()
            if (!active()) throw CancellationException()
            entries[source] = tags
            SourceTagList(tags.map { it.name }.distinct(), SourceContinuation.End)
        }
    }
    init {
        allDirectories.forEach { (source, directory) -> viewModelScope.launch {
            directory.state.collect { result ->
                if (session.accepts(identity) && source in enabledSources) states.update { it + (source to result) }
            }
        } }
    }
    fun selectionChanged() {
        val previous = enabledSources
        enabledSources = availableSources.filter(selection::enabled)
        (previous - enabledSources.toSet()).forEach { allDirectories.getValue(it).leave() }
        states.value = states.value.filterKeys { it in enabledSources }
        (enabledSources - previous.toSet()).forEach { source ->
            allDirectories.getValue(source).start()
            states.value = states.value + (source to allDirectories.getValue(source).state.value)
        }
    }
    fun start() = directories.values.forEach { it.start() }
    fun refresh() = directories.values.forEach { it.refresh() }
    fun leave() = directories.values.forEach { it.leave() }
    fun targets(name: String) = directories.keys.flatMap { source ->
        entries[source].orEmpty().filter { it.name == name }.map { TagTarget(source, it.query, it.category) }
    }.distinct()
    fun categories() = entries.filterKeys { states.value[it]?.tags?.isNotEmpty() == true }
        .values.flatten().filter { it.category }.map { it.name }.distinct()
}

@Composable
internal fun PrivateTagsPage(session: WorldSession, bottom: Dp, settings: () -> Unit, sources: () -> Unit,
    search: () -> Unit, reportScroll: (LazyListState) -> Unit, openTag: (String, List<TagTarget>) -> Unit,
    openRankings: (RankingPeriod) -> Unit = {}) {
    val model = preloadedPages(session).privateTags()
    val gallerySources = listOf(EH_SOURCE, PrivateCatalog.EX).filter(model.selection::enabled)
    val dictionary = galleryTagsModel(session, enabled = gallerySources.isNotEmpty())
    val words by dictionary.state.collectAsStateWithLifecycle()
    val states by model.states.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    LaunchedEffect(model, lifecycle) { if (lifecycle == Lifecycle.State.RESUMED) model.start() }
    var query by rememberSaveable { mutableStateOf("") }
    var showStatus by rememberSaveable { mutableStateOf(false) }
    val tagSources = (model.directories.keys + gallerySources).distinct()
    var limit by remember(query) { mutableIntStateOf(60) }
    val useGallery = gallerySources.isNotEmpty()
    val wordList = words.dictionary.takeIf { useGallery }
    // Keep the previous page visible while the same dictionary search grows.
    val matches = if (wordList != null) key(wordList, query) {
        val page by produceState<GalleryTagMatches?>(null, limit) { value = wordList.search(query, null, limit) }
        page
    } else null
    val searching = wordList != null && (matches == null || matches.more && matches.entries.size < limit)
    val names = remember(states, matches, query) {
        val categories = states.values.flatMap { it.tags }
        (categories.filter { it.contains(query.trim(), true) } + matches?.entries.orEmpty().map { it.name }).distinct()
    }
    fun choose(name: String) {
        val targets = (model.targets(name) + matches?.entries.orEmpty().filter { it.name == name }.flatMap {
            gallerySources.map { source -> TagTarget(source, it.query) }
        }).distinct()
        openTag(name, targets)
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val scroll = rememberLazyListState()
    val submit = {
        keyboard?.hide(); focus.clearFocus()
        scope.launch { scroll.scrollToItem(0) }
        Unit
    }
    val busy = states.values.any { it.busy } || (useGallery && words.busy)
    val pending = searching || (useGallery && !words.ready && words.message == null) ||
        model.directories.keys.any { states[it]?.attempted != true }
    val failures = (states.values.mapNotNull { it.error ?: it.appendError } +
        listOfNotNull(words.message?.takeIf { useGallery && !words.ready })).distinct()
    val refresh = {
        model.refresh()
        if (gallerySources.isNotEmpty()) dictionary.refresh()
    }
    TagSourceFeedback(states) { showStatus = true }
    if (gallerySources.isNotEmpty()) {
        ToastEffect(words.message, if (words.ready) NoticeTone.INFO else NoticeTone.ERROR,
            busy = words.busy, actionLabel = "查看来源", onAction = { showStatus = true })
    }
    SideEffect { reportScroll(scroll) }
    if (showStatus) ReferenceSheet(onDismissRequest = { showStatus = false }, title = { Text("标签来源") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            model.directories.forEach { (source, directory) ->
                val state = states[source] ?: SourceTagsState()
                Text(if (source == JM_SOURCE) "JMComic" else "PicACG", style = MaterialTheme.typography.titleMedium)
                val error = state.error ?: state.appendError
                Text(error ?: state.notice ?: when {
                    state.busy -> "正在读取分类与标签…"
                    state.loaded -> "已读取 ${state.tags.size} 个分类与标签"
                    else -> "尚未读取"
                }, color = if (error != null) MaterialTheme.colorScheme.error else ReadingSurfaceStyle.muted)
                if (state.busy) TextButton(directory::cancel) { Text("取消请求") }
                else TextButton(feedbackAttempt(directory::refresh)) { Text(if (error != null) "重试" else "刷新") }
                HorizontalDivider()
            }
            if (gallerySources.isNotEmpty()) {
                Text(words.message ?: if (words.dictionary == null) "尚未导入中文标签词库，可在图源管理中配置" else "中文标签词库已载入")
                if (words.message != null) TextButton(feedbackAttempt(dictionary::refresh), enabled = !words.busy) { Text("重新读取词库") }
            }
        }
    }, confirmButton = { TextButton({ showStatus = false }) { Text("关闭") } },
        dismissButton = { TextButton({ showStatus = false; sources() }) { Text("图源管理") } })
    val topics = if (query.isBlank()) model.categories().take(4) else emptyList()
    ReferenceRefreshColumn(refreshing = busy, refresh = refresh, state = scroll,
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("heading") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DiscoveryHeading("private-tags-settings", settings, "标签")
                ReferenceSearchField(query, { query = it.take(200) }, "查找标签",
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { submit() }),
                    modifier = Modifier.fillMaxWidth())
            }
        }
        if (query.isBlank()) item("rankings") {
            Box(Modifier.padding(top = 6.dp)) { TagRankingSection(openRankings) }
        }
        if (topics.isNotEmpty()) item("topics") {
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("按题材探索", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                TagTopicGrid(topics, ::choose)
            }
        }
        item("all-heading") {
            Box(Modifier.padding(top = 6.dp)) {
                TagListHeading(query.isNotBlank(), minOf(limit, names.size)) { showStatus = true }
            }
        }
        when {
            names.isNotEmpty() -> tagPillItems(names.take(limit), ::choose)
            busy || pending -> item("layout") { ReadTagPlaceholder() }
            failures.isNotEmpty() -> item("read-failure") { ReadFailure(failures.joinToString("\n"), refresh) }
            else -> item("empty") {
                ReferenceEmptyState(when {
                    tagSources.isEmpty() -> "当前没有启用图源，请到图源管理打开开关"
                    states.values.any { it.notice != null } -> "标签暂未载入，可查看来源并重试"
                    query.isNotBlank() -> "没有匹配标签，可按关键词搜索作品"
                    else -> "暂无标签，可刷新或配置图源"
                }) {
                    if (tagSources.isEmpty()) TextButton(onClick = sources) { Text("图源管理") }
                    else if (query.isNotBlank()) TextButton(onClick = { openTag(query.trim(), emptyList()) }) { Text("搜索作品") }
                }
            }
        }
        item("more") {
            key(query) {
                AutomaticPagination(scroll, "more", limit, !busy && !pending && (names.size > limit || matches?.more == true)) {
                    limit += 60
                }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                if ((busy || searching) && names.isNotEmpty()) RequestLoading()
            }
        }
        if (query.isBlank() || names.isNotEmpty() || failures.isNotEmpty()) item("actions") {
            FilledTonalButton(onClick = feedbackAttempt({ if (query.isBlank()) search() else openTag(query.trim(), emptyList()) }),
                shape = ReadingSurfaceStyle.capsuleShape,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = ReadingSurfaceStyle.action,
                    contentColor = ReadingSurfaceStyle.accentInk),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                Text("搜索作品", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
