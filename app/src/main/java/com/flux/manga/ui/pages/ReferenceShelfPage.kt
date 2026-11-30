package com.flux.manga.ui.pages

import com.flux.manga.R
import com.flux.manga.ui.LucideIcon
import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.flux.manga.session.WorldSession
import com.flux.manga.data.LocalSearchField
import com.flux.manga.ui.navigation.PrototypeWorld
import com.flux.manga.ui.navigation.ShelfSection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun ReferenceShelfPage(
    session: WorldSession, bottomClearance: Dp, open: (ShelfBook) -> Unit, read: (ShelfBook) -> Unit,
    addCbz: () -> Unit, localLibrary: () -> Unit, onlineLibrary: () -> Unit, sources: () -> Unit,
    search: () -> Unit, settings: () -> Unit, samples: () -> Unit, probe: () -> Unit, glass: () -> Unit,
    failSwitch: () -> Unit, list: (ShelfSection) -> Unit, reportScroll: (() -> Unit) -> Unit,
    section: ShelfSection? = null, back: () -> Unit = {}, switchError: String? = null,
    offline: (ShelfBook) -> Unit = open, downloads: () -> Unit = settings,
    storage: () -> Unit = settings, statistics: () -> Unit = settings,
    exportRecords: () -> Unit = settings,
    searchMode: Boolean = false, account: () -> Unit = sources, komgaAccount: () -> Unit = sources, copyAccount: () -> Unit = sources,
    initialAuthor: String = "",
) {
    val app = LocalContext.current.applicationContext as Application
    val model = preloadedPages(session).shelf()
    val state by model.state.collectAsStateWithLifecycle()
    val informationModel = rememberBookInformation(session)
    val informationState by informationModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(informationState.running, informationState.revision) {
        if (!informationState.running && informationState.revision > 0) model.refresh(silent = true)
    }
    val filterName by model.filter.collectAsStateWithLifecycle()
    val filter = ShelfFilter.entries.firstOrNull { it.name == filterName } ?: ShelfFilter.ALL
    val resultSlide = shelfResultSlide(filter)
    val identity by session.identity.collectAsStateWithLifecycle()
    val world = identity.world
    val public = world == PrototypeWorld.SFW
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    LaunchedEffect(model, lifecycle) { if (lifecycle == Lifecycle.State.RESUMED) model.refresh(silent = true) }
    var panel by rememberSaveable { mutableStateOf<String?>(null) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selectedKeys by rememberSaveable { mutableStateOf(emptyList<String>()) }
    androidx.activity.compose.BackHandler(selecting) {
        if (state.batchBusy) model.cancelBatch()
        else { selecting = false; selectedKeys = emptyList() }
    }
    var query by rememberSaveable(initialAuthor) { mutableStateOf(initialAuthor) }
    var searchField by rememberSaveable(initialAuthor) { mutableStateOf(if (initialAuthor.isBlank()) LocalSearchField.ALL else LocalSearchField.AUTHOR) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    val isRoot = section == null && !searchMode
    val books = remember(state.books, isRoot, favoritesOnly, section, filter, state.sort, state.sortDirection, query, searchField) {
        shelfResults(state.books, isRoot || favoritesOnly,
            section == ShelfSection.HISTORY, filter, state.sort, query, searchField, state.sortDirection)
    }
    val visibleKeys = books.map { it.stableKey }
    LaunchedEffect(visibleKeys) { selectedKeys = selectedKeys.filter { it in visibleKeys } }
    LaunchedEffect(state.batchCompleted) { selectedKeys = selectedKeys.filterNot { it in state.batchCompleted } }
    val canEdit = !state.loading && !state.batchBusy && state.saving.isEmpty()
    fun toggle(book: ShelfBook) {
        if (canEdit) selectedKeys = if (book.stableKey in selectedKeys) selectedKeys - book.stableKey else selectedKeys + book.stableKey
    }
    val recent = remember(state.books) { recentReadable(state.books) }
    val scroll = rememberLazyGridState()
    val bookIndices = remember(books) { books.mapIndexed { index, book -> book.stableKey to index }.toMap() }
    val lastVisibleBook by remember(scroll, bookIndices) { derivedStateOf {
        scroll.layoutInfo.visibleItemsInfo.maxOfOrNull { item -> (item.key as? String)?.let(bookIndices::get) ?: -1 } ?: -1
    } }
    LaunchedEffect(model, scroll) {
        snapshotFlow { scroll.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }.toSet() }
            .collect { model.visibleBooks(it) }
    }
    DisposableEffect(model, lifecycle) { onDispose { if (lifecycle == Lifecycle.State.RESUMED) model.pauseInformation() } }
    val loadingScroll = rememberLazyGridState()
    // The short initial loading/empty frame must not clamp a restored content anchor.
    val shownScroll = if (state.loading && state.books.isEmpty()) loadingScroll else scroll
    SideEffect { reportScroll { shownScroll.firstVisibleItemIndex; shownScroll.firstVisibleItemScrollOffset; Unit } }
    val fontScale = LocalDensity.current.fontScale
    val collectionHeader: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().then(if (isRoot) Modifier.readingPageBackdrop() else Modifier.background(ReadingSurfaceStyle.pageTop)),
            verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
              FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp),
                  itemVerticalAlignment = Alignment.CenterVertically) {
                Text(if (searchMode) "搜索结果" else if (isRoot) "收藏" else "书目", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() })
                Text(when {
                    state.loading && state.books.isEmpty() -> "读取中…"
                    else -> "${books.size} 部${if (state.errors.isNotEmpty()) " · 待确认" else ""}"
                },
                    style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
                if (selecting) Text("已选 ${selectedKeys.size} 部",
                    style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
              }
                ShelfTextButton("批量", { selecting = true; selectedKeys = emptyList() }, enabled = canEdit && !selecting,
                    modifier = Modifier.testTag("shelf-batch-toggle"))
                IconButton(onClick = { panel = "filters" }, enabled = !state.batchBusy, modifier = Modifier.testTag("shelf-actions")
                    .semantics { contentDescription = "筛选与排序" }) { ReferenceIcon(ReferenceSymbol.OPTIONS) }
                IconButton(onClick = { model.layout(if (state.layout == ShelfLayout.GRID) ShelfLayout.LIST else ShelfLayout.GRID) },
                    modifier = Modifier.testTag("shelf-layout").semantics {
                        stateDescription = if (state.layout == ShelfLayout.GRID) "网格视图" else "列表视图"
                        contentDescription = if (state.layout == ShelfLayout.GRID) "切换列表视图" else "切换网格视图"
                    }) {
                    LucideIcon(if (state.layout == ShelfLayout.GRID) R.drawable.lucide_list else R.drawable.lucide_grid_2x2)
                }
            }
            if (isRoot) ShelfReadingFilters(filter, model::filter, enabled = !state.batchBusy)
            if (!isRoot && (filter != ShelfFilter.ALL || favoritesOnly || searchField != LocalSearchField.ALL)) {
                FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(listOfNotNull(filter.takeIf { it != ShelfFilter.ALL }?.label,
                        "仅收藏".takeIf { favoritesOnly },
                        searchField.takeIf { it != LocalSearchField.ALL }?.label).joinToString(" · "),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { favoritesOnly = false; model.filter(ShelfFilter.ALL); searchField = LocalSearchField.ALL }, enabled = !state.batchBusy) { Text("重置") }
                }
            }
            if (selecting) ShelfSelectionBar(
                canEdit = canEdit, hasBooks = books.isNotEmpty(), hasSelection = selectedKeys.isNotEmpty(),
                selectAll = { selectedKeys = visibleKeys }, clear = { selectedKeys = emptyList() },
                unfavorite = { model.batch(selectedKeys.toSet(), ShelfBatchAction.UNFAVORITE) },
                cancel = {
                    if (state.batchBusy) model.cancelBatch()
                    else { selecting = false; selectedKeys = emptyList() }
                },
            )
            if (state.batchBusy) {
                Text("正在处理 ${state.batchProcessed}/${state.batchTotal} 部")
                if (!selecting) TextButton(model::cancelBatch) { Text("停止处理") }
            }
            state.batchMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            state.informationMessage?.let { message ->
                Text(message, style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
                if (!state.informationBusy && state.informationFailed.isNotEmpty()) {
                    RequestFeedback(message, persistent = false)
                    TextButton(onClick = feedbackAttempt(model::retryInformation)) { Text("重试失败或未完成的作品") }
                }
            }


        }
    }
    ReferenceRefreshBox((state.loading && state.showLoading) || state.informationBusy, feedbackAttempt { model.refresh() }, Modifier.fillMaxSize(),
        enabled = canEdit && !selecting) { BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = shelfColumns(maxWidth.value, fontScale, state.layout)
        PreloadBookCovers(books, lastVisibleBook + 1, columns, { it.stableKey }, model::warmCover)
        Column(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Fixed(columns), state = shownScroll,
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("reference-shelf"),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = bottomClearance),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "heading", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!isRoot) SettingsHeading(when {
                        searchMode -> "本机书目搜索"
                        section == ShelfSection.HISTORY -> "阅读记录"
                        else -> "全部书目"
                    }, "", back, actions = {
                        ReferenceActionsButton("书目操作", { panel = "more" }, Modifier.testTag("shelf-page-actions"))
                    }) else {
                        ReferencePageHeader("我的书库") {
                            IconButton(onClick = { panel = "add" }, modifier = Modifier.testTag("shelf-add").semantics { contentDescription = "添加书目" }) {
                                LucideIcon(R.drawable.lucide_plus)
                            }
                            ReferenceMoreButton("设置", "shelf-more", settings)
                        }
                    }
                    if (informationState.running) TextButton({ panel = "information" }) { Text("正在补齐作品资料 · ${informationState.processed}/${informationState.total}") }
                    switchError?.let { RequestFeedback(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                    if (state.loading && state.showLoading) {
                        Text(if (state.books.isEmpty()) "正在读取书库…" else "正在刷新，保留已显示书目",
                            modifier = Modifier.testTag("shelf-loading").semantics { liveRegion = LiveRegionMode.Polite })
                        RequestLoading()
                    }
                    if (state.errors.isNotEmpty()) Text(
                        if (state.books.isEmpty()) "书库尚未读出" else "部分内容待确认，已保留可用书目",
                        modifier = Modifier.testTag("shelf-error").semantics { liveRegion = LiveRegionMode.Polite })
                    state.errors.forEach { RequestFeedback(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                    if (state.errors.isNotEmpty()) TextButton(onClick = feedbackAttempt(model::refresh), enabled = !state.loading) { Text("重试读取书库") }
                }
            }
            // Keep these structural keys in both modes so book anchors do not change.
            if (isRoot) {
                item(key = "continue", span = { GridItemSpan(maxLineSpan) }) {
                  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DiscoverySectionHeading("继续阅读", "shelf-history", "阅读记录") { list(ShelfSection.HISTORY) }
                    if (recent.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        recent.forEachIndexed { index, book -> key(book.stableKey) {
                            ContinueCover(book, model, open, read, Modifier.weight(1f)
                                .testTag(if (index == 0) "shelf-continue" else "shelf-continue-${index + 1}"))
                        } }
                        repeat(3 - recent.size) { Spacer(Modifier.weight(1f)) }
                    }
                    else if (state.loading) Surface(modifier = Modifier.readingCardShadow(MaterialTheme.shapes.large),
                        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant) {
                        Box(Modifier.fillMaxWidth().heightIn(min = 152.dp), contentAlignment = Alignment.Center) { Text("正在读取阅读记录…") }
                    }
                    else if (!state.loading) ReferenceEmptyState(if (state.errors.isEmpty()) "还没有可继续的阅读记录" else "暂时没有可确认的续读记录") {
                        TextButton(onClick = { list(ShelfSection.ALL) }) { Text("选择书目，开始阅读") }
                    }
                  }
                }
            } else item(key = "query", span = { GridItemSpan(maxLineSpan) }) {
                LibraryQueryField(query, { query = it }, "shelf-query", searchField.placeholder)
            }
            stickyHeader(key = "collection-heading") { collectionHeader() }
            if (state.loading && state.books.isEmpty()) item(key = "read-layout", span = { GridItemSpan(maxLineSpan) }) { ReadLayoutPlaceholder() }
            if (books.isEmpty() && !state.loading) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                Column(resultSlide.testTag("shelf-empty").semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(when {
                        state.errors.isNotEmpty() -> "部分书目暂不可用，请重试"
                        searchMode && state.books.isEmpty() -> "还没有可搜索的本机书目"
                        searchMode -> "没有符合当前查询与筛选的书目"
                        query.isNotBlank() || favoritesOnly || filter != ShelfFilter.ALL -> "没有符合条件的书目"
                        section == ShelfSection.HISTORY -> "尚无阅读记录"
                        isRoot -> "还没有收藏，去全部书目添加喜欢的故事"
                        else -> "还没有书目"
                    })
                    if (state.errors.isNotEmpty()) TextButton(onClick = feedbackAttempt(model::refresh)) { Text("重试读取书库") }
                    else if (!isRoot && (favoritesOnly || filter != ShelfFilter.ALL || query.isNotBlank() || searchField != LocalSearchField.ALL))
                        TextButton(onClick = { favoritesOnly = false; model.filter(ShelfFilter.ALL); query = ""; searchField = LocalSearchField.ALL }) { Text("清除全部筛选") }
                    else if (filter != ShelfFilter.ALL || query.isNotBlank()) TextButton(onClick = { model.filter(ShelfFilter.ALL); query = "" }) { Text("清除筛选") }
                    else if (isRoot || section == ShelfSection.HISTORY) TextButton(onClick = { list(ShelfSection.ALL) }) { Text("查看全部书目") }
                    else TextButton(onClick = { panel = "add" }) { Text("添加书目") }
                }
            }
            val groups = if (section == ShelfSection.HISTORY && state.sort == ShelfSort.RECENT)
                books.groupBy { readingDay(it) } else mapOf("" to books)
            groups.forEach { (day, rows) ->
                if (day.isNotEmpty()) item(key = "day:$day", span = { GridItemSpan(maxLineSpan) }) {
                    Text(day, style = MaterialTheme.typography.titleMedium, modifier = resultSlide.semantics { heading() })
                }
                items(rows, key = { it.stableKey }, contentType = { state.layout }) { book ->
                  Box(resultSlide) {
                    ShelfTile(book, model, state.layout == ShelfLayout.LIST, open,
                        selecting, book.stableKey in selectedKeys, canEdit,
                        toggle = { toggle(book) }, startSelection = { if (canEdit) { selecting = true; selectedKeys = listOf(book.stableKey) } })
                  }
                }
            }

        }
    }
    }
    }
    if (panel != null) ShelfPanel(when (panel) { "add" -> "添加书目"; "filters", "sort" -> "筛选与排序"; "dev" -> "开发验证"; "help" -> "书目说明"; "information" -> "作品资料"; else -> "书库操作" }, { panel = null }) {
        fun run(action: () -> Unit) { panel = null; action() }
        when (panel) {
            "information" -> BookInformationPanel(informationModel)
            "add" -> {
                if (public) PanelAction("导入本地 CBZ") { run(addCbz) }
                PanelAction("从图源导入") { run(sources) }
                if (public) PanelAction("本地文件管理") { run(localLibrary) }
                PanelAction("在线书目管理") { run(onlineLibrary) }
            }
            "filters", "sort" -> {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LibraryQueryField(query, { query = it }, "shelf-filter-query", searchField.placeholder, enabled = !state.batchBusy)
                        if (query.isNotBlank() && !state.loading) {
                            Text("匹配 ${books.size} 部", style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
                        }
                        if (!isRoot) SettingsDisclosure("搜索范围", searchField.label) {
                            LocalSearchFieldOptions(searchField) { searchField = it }
                        }
                    }
                    HorizontalDivider(color = ReadingSurfaceStyle.outline)
                    if (!isRoot) {
                        ShelfFilterSection("阅读状态") {
                            ShelfReadingFilters(filter, model::filter, enabled = !state.batchBusy)
                            FilterChip(favoritesOnly, { favoritesOnly = !favoritesOnly }, enabled = !state.batchBusy,
                                label = { Text("仅收藏") })
                        }
                    }
                    if (filter == ShelfFilter.READ) Text("本地读到末页计为已读；在线总量未知时计为在读。",
                        style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
                    ShelfFilterSection("排序依据") {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ShelfSort.entries.forEach { value ->
                                FilterChip(state.sort == value, { model.sort(value) }, enabled = !state.batchBusy,
                                    label = { Text(value.label) })
                            }
                        }
                        if (state.sort == ShelfSort.IMPORTED) Text("本地书目按导入时间排列，在线书目列在其后。",
                            style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
                    }
                    ShelfFilterSection("排列顺序") {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            ShelfSortDirection.entries.forEachIndexed { index, value ->
                                SegmentedButton(selected = state.sortDirection == value, onClick = { model.sortDirection(value) },
                                    shape = SegmentedButtonDefaults.itemShape(index, ShelfSortDirection.entries.size),
                                    enabled = !state.batchBusy, icon = {}) { Text(value.label) }
                            }
                        }
                    }
                }
            }
            "help" -> Text(when {
                searchMode -> "搜索本机书名，以及本地 CBZ 的作者、卷号和简介。多个筛选条件需同时满足；清除筛选会保留关键词。"
                section == ShelfSection.HISTORY -> "显示读过的作品。仅浏览过详情的作品请在首页“最近观看”中查看。"
                else -> "显示本机全部书目。取消收藏会保留书目和阅读进度。"
            })
            else -> {
                if (!isRoot) PanelAction("添加书目") { panel = "add" }
                if (!searchMode) PanelAction("搜索") { run(search) }
                if (section != ShelfSection.ALL) PanelAction("全部书目") { run { list(ShelfSection.ALL) } }
                if (section != ShelfSection.HISTORY) PanelAction("阅读记录") { run { list(ShelfSection.HISTORY) } }
                PanelAction("筛选与排序") { panel = "filters" }
                PanelAction("设置") { run(settings) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShelfReadingFilters(filter: ShelfFilter, select: (ShelfFilter) -> Unit, enabled: Boolean = true) {
    val positions = remember { mutableStateMapOf<ShelfFilter, androidx.compose.ui.geometry.Rect>() }
    Box(Modifier.fillMaxWidth().testTag("shelf-reading-filters")) {
      positions[filter]?.let { ShelfFilterIndicator(it, Modifier.matchParentSize()) }
      FlowRow(itemVerticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
          modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShelfFilter.entries.forEach { value ->
            ShelfTextButton(value.label, { select(value) }, enabled = enabled, selected = filter == value, drawSelection = false,
                modifier = Modifier.testTag("shelf-filter-${value.name}")
                    .onGloballyPositioned { positions[value] = it.boundsInParent() })
        }
      }
    }
}

@Composable
private fun ShelfFilterSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

@Composable
private fun ShelfPanel(title: String, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ReferenceSheet(onDismissRequest = dismiss, title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), content = content) },
        confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } })
}

@Composable
private fun PanelAction(label: String, enabled: Boolean = true, action: () -> Unit) {
    TextButton(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 12.dp)) {
        Text(label, Modifier.weight(1f, fill = false))
        if (enabled) { Spacer(Modifier.width(8.dp)); SettingsChevron() }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfTile(book: ShelfBook, model: ShelfViewModel, row: Boolean, open: (ShelfBook) -> Unit,
    selecting: Boolean, checked: Boolean, enabled: Boolean, toggle: () -> Unit, startSelection: () -> Unit) {
    val details = Modifier.combinedClickable(enabled = enabled, onClick = { if (selecting) toggle() else open(book) },
        onLongClick = if (selecting) null else startSelection,
        onClickLabel = if (selecting) "选择《${book.title}》" else "查看《${book.title}》详情",
        onLongClickLabel = if (selecting) null else "批量选择")
        .semantics { if (selecting) { role = Role.Checkbox; toggleableState = if (checked) ToggleableState.On else ToggleableState.Off; contentDescription = "选择书目：${book.title}" } }
    @Composable fun Info(modifier: Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(book.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            ShelfUpdateLabel(book.information, book.chapterId, book.online)
            Text(shelfReadingLabel(
                if (book.hasProgress && !book.validProgress) "阅读位置待核对" else book.status.label,
                book.information, book.chapterId, book.online),
                style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
            if (!book.available) Text(if (book.online) "来源已失效" else "副本缺失", style = MaterialTheme.typography.bodySmall)
        }
    }
    @Composable fun Cover(modifier: Modifier) {
        Box(modifier) {
            ShelfCover(book, model, Modifier.fillMaxSize())
            if (selecting) {
                if (checked) Box(Modifier.matchParentSize().border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)))
                ShelfSelectionBadge(checked, Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
        }
    }
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("shelf-book-${book.stableKey}").then(details)) {
        if (row && maxWidth >= 300.dp && fontScale < 1.5f) Row(horizontalArrangement = Arrangement.spacedBy(ReadingSurfaceStyle.sideBookTitleGap)) {
            Cover(Modifier.width(98.dp).aspectRatio(ReadingSurfaceStyle.bookCoverRatio))
            Info(Modifier.weight(1f))
        } else Column(verticalArrangement = Arrangement.spacedBy(ReadingSurfaceStyle.stackedBookTitleGap)) {
            Cover((if (row) Modifier.width(126.dp) else Modifier.fillMaxWidth()).aspectRatio(ReadingSurfaceStyle.bookCoverRatio))
            Info(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ShelfCover(book: ShelfBook, model: ShelfViewModel, modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop, integrated: Boolean = false, resumeCover: Boolean = false) {
    val visibility by model.session.state.collectAsState()
    val private = book.key.world == PrototypeWorld.NSFW
    val epoch = if (private) visibility.visibilityEpoch else 0L
    val revision by model.session.pageCovers().revision.collectAsState()
    var bitmap by remember(model, book.stableKey, book.available, epoch, revision) { mutableStateOf(model.cachedCover(book)) }
    var failed by remember(model, book.stableKey) { mutableStateOf(false) }
    var missing by remember(model, book.stableKey) { mutableStateOf(false) }
    var attempt by remember(model, book.stableKey) { mutableIntStateOf(0) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val active = lifecycle.isAtLeast(Lifecycle.State.STARTED) && visibility.foreground &&
        visibility.phase == com.flux.manga.session.SwitchPhase.Stable
    LaunchedEffect(model, book.stableKey, book.available, book.information?.coverReady, active, visibility.visibilityEpoch, attempt, revision) {
        if (!active) { if (private) bitmap = null; return@LaunchedEffect }
        model.prepareInformation(book)
        if (bitmap != null) return@LaunchedEffect
        failed = false; missing = false
        try { bitmap = model.cover(book); missing = bitmap == null }
        catch (cancelled: CancellationException) {
            if (currentCoroutineContext().isActive) failed = true
            throw cancelled
        }
        catch (_: com.flux.manga.core.SourceException.NotFound) { missing = true }
        catch (_: Exception) { failed = true }
    }
    if (resumeCover && (bitmap == null || private && !active)) {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 6.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
            Text(book.title, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    CoverArtwork(bitmap?.takeIf { !private || active }, active && book.available && bitmap == null && !failed && !missing,
        when { !book.available -> "封面不可用"; !active -> "封面"; missing -> "暂无封面"; failed -> "封面加载失败"; else -> "正在加载封面" },
        modifier, retry = if (active && failed) ({ model.session.pageCovers().retry(book.key.sourceId, book.key.mangaId); attempt++ }) else null,
        description = "《${book.title}》封面", contentScale = contentScale, integrated = integrated)
}

@Composable
private fun ContinueCover(book: ShelfBook, model: ShelfViewModel, open: (ShelfBook) -> Unit,
                          read: (ShelfBook) -> Unit, modifier: Modifier) {
    val context = LocalContext.current.applicationContext
    val session = model.session
    val identity = session.identity.value
    val visibility by session.state.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val active = lifecycle.isAtLeast(Lifecycle.State.STARTED) && visibility.foreground &&
        visibility.phase == com.flux.manga.session.SwitchPhase.Stable
    val chapterId = book.chapterId
    val groups = book.information?.chapterGroups.orEmpty()
    val chapter by key(identity, book.key, chapterId) {
        produceState<String?>(null, active, groups) {
            if (!active || !book.online || chapterId == null) { value = null; return@produceState }
            val title = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.flux.manga.data.readDisplayCache {
                    DetailPageCache(context, session, book.key.sourceId, book.key.mangaId).resumeChapterName(chapterId, groups)
                }
            }
            if (session.accepts(identity) && session.state.value.foreground) value = title
        }
    }
    val progress = chapter?.let { "看到$it" } ?: "看到第 ${book.ordinal} 页"
    val shape = RoundedCornerShape(11.dp)
    Box(modifier.heightIn(min = 152.dp).readingCardShadow(shape).clip(shape)) {
        ShelfCover(book, model, Modifier.matchParentSize()
            .clickable(role = Role.Button, onClickLabel = "查看详情") { open(book) }
            .semantics { contentDescription = book.title }, integrated = true, resumeCover = true)
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .84f))))
            .padding(start = 6.dp, end = 6.dp, top = 18.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(progress, color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.clickable(role = Role.Button, onClickLabel = "继续观看") { read(book) }
                .semantics { contentDescription = "${book.title}，$progress，继续观看" },
                horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                LucideIcon(R.drawable.lucide_play, Modifier.size(12.dp), Color.White)
                Text("继续观看", color = Color.White, style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                    fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
