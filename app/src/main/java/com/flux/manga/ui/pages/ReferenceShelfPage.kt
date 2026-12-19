package com.flux.manga.ui.pages

import com.flux.manga.R
import com.flux.manga.ui.LucideIcon
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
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
import com.flux.manga.session.WorldSession
import com.flux.manga.data.LocalSearchField
import com.flux.manga.ui.navigation.PrototypeWorld
import com.flux.manga.ui.navigation.ShelfSection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun ReferenceShelfPage(
    session: WorldSession, bottomClearance: Dp, open: (ShelfBook) -> Unit, read: (ShelfBook) -> Unit,
    addCbz: () -> Unit, localLibrary: () -> Unit, onlineLibrary: () -> Unit, sources: () -> Unit,
    search: () -> Unit, settings: () -> Unit, samples: () -> Unit, probe: () -> Unit, glass: () -> Unit,
    failSwitch: () -> Unit, list: (ShelfSection) -> Unit, groups: () -> Unit, reportScroll: (() -> Unit) -> Unit,
    section: ShelfSection? = null, back: () -> Unit = {}, switchError: String? = null,
    offline: (ShelfBook) -> Unit = open, downloads: () -> Unit = settings,
    storage: () -> Unit = settings, statistics: () -> Unit = settings,
    exportRecords: () -> Unit = settings,
    searchMode: Boolean = false, account: () -> Unit = sources, komgaAccount: () -> Unit = sources, copyAccount: () -> Unit = sources,
    initialAuthor: String = "",
) {
    val model = preloadedPages(session).shelf()
    val state by model.state.collectAsStateWithLifecycle()
    val feedback = LocalRequestFeedback.current
    ToastEffect(switchError, NoticeTone.ERROR)
    if (!state.loading && state.errors.isNotEmpty()) {
        ToastEffect(state.errors.joinToString(" · "), NoticeTone.ERROR, actionLabel = "重试", onAction = model::refresh)
    }
    LaunchedEffect(feedback, state.batchBusy, state.batchMessage) {
        val message = state.batchMessage
        if (!state.batchBusy && !message.isNullOrBlank()) {
            feedback?.show(message, NoticeTone.INFO)
            model.clearBatchMessage()
        }
    }
    LaunchedEffect(feedback, state.informationBusy, state.informationMessage, state.informationFailed) {
        val message = state.informationMessage
        if (!state.informationBusy && !message.isNullOrBlank()) {
            if (state.informationFailed.isNotEmpty()) feedback?.show(message, NoticeTone.INFO, "重试", model::retryInformation)
            else feedback?.show(message, NoticeTone.SUCCESS)
            model.clearInformationMessage()
        }
    }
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
    var organizing by rememberSaveable { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selectedKeys by rememberSaveable { mutableStateOf(emptyList<String>()) }
    androidx.activity.compose.BackHandler(selecting) {
        if (state.batchBusy) model.cancelBatch()
        else { organizing = false; selecting = false; selectedKeys = emptyList() }
    }
    var query by rememberSaveable(initialAuthor) { mutableStateOf(initialAuthor) }
    var searchField by rememberSaveable(initialAuthor) { mutableStateOf(if (initialAuthor.isBlank()) LocalSearchField.ALL else LocalSearchField.AUTHOR) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    val isRoot = section == null && !searchMode
    val books = remember(state.books, isRoot, favoritesOnly, section, filter, state.sort, state.sortDirection, query, searchField) {
        shelfResults(state.books, isRoot || favoritesOnly,
            section == ShelfSection.HISTORY, filter, state.sort, query, searchField, state.sortDirection)
    }
    val visibleKeys = remember(books) { books.map { it.stableKey } }
    LaunchedEffect(visibleKeys) {
        if (selectedKeys.isNotEmpty()) selectedKeys = selectedKeys.intersect(visibleKeys.toSet()).toList()
    }
    LaunchedEffect(state.batchCompleted) { selectedKeys = selectedKeys.filterNot { it in state.batchCompleted } }
    val canEdit = !state.loading && !state.batchBusy && state.saving.isEmpty()
    fun toggle(book: ShelfBook) {
        if (canEdit) selectedKeys = if (book.stableKey in selectedKeys) selectedKeys - book.stableKey else selectedKeys + book.stableKey
    }
    if (organizing && selecting) {
        val selection = remember(books, selectedKeys) {
            val keys = selectedKeys.toSet()
            books.filter { it.stableKey in keys }
        }
        ShelfGroupSheet(session, selection, canEdit && state.errors.isEmpty() && selection.size == selectedKeys.size,
            dismiss = { organizing = false }, done = { organizing = false; selectedKeys = emptyList(); selecting = false })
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
        Column(Modifier.fillMaxWidth().background(ReadingSurfaceStyle.pageTop).padding(top = 6.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (selecting || state.batchBusy) {
                ShelfSelectionBar(
                    canEdit = canEdit, hasBooks = books.isNotEmpty(), count = selectedKeys.size, processing = state.batchBusy,
                    selectAll = { selectedKeys = visibleKeys }, clear = { selectedKeys = emptyList() },
                    organize = { organizing = true },
                    unfavorite = { model.batch(selectedKeys.toSet(), ShelfBatchAction.UNFAVORITE) },
                    cancel = {
                        if (state.batchBusy) model.cancelBatch()
                        else { selecting = false; selectedKeys = emptyList() }
                    },
                )
                if (state.batchBusy) Box(Modifier.fillMaxWidth().heightIn(min = 54.dp), contentAlignment = Alignment.Center) {
                    Text("正在处理 ${state.batchProcessed}/${state.batchTotal} 部", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        Text(if (searchMode) "搜索结果" else if (isRoot) "收藏" else "书目", style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() })
                        Surface(shape = CircleShape, color = ReadingSurfaceStyle.action) {
                            Text("${books.size}", Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                .semantics { contentDescription = "${books.size} 部" },
                                style = MaterialTheme.typography.labelSmall, color = ReadingSurfaceStyle.muted)
                        }
                    }
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { selecting = true; selectedKeys = emptyList() }, enabled = canEdit,
                                modifier = Modifier.heightIn(min = 32.dp).testTag("shelf-batch-toggle"),
                                shape = CircleShape, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                colors = ButtonDefaults.textButtonColors(containerColor = ReadingSurfaceStyle.action,
                                    contentColor = MaterialTheme.colorScheme.onSurface)) { Text("批量") }
                            IconButton(onClick = { panel = "filters" }, enabled = !state.batchBusy,
                                modifier = Modifier.size(36.dp).testTag("shelf-actions")
                                    .semantics { contentDescription = "筛选与排序" }) { ReferenceIcon(ReferenceSymbol.OPTIONS) }
                            IconButton(onClick = { model.layout(if (state.layout == ShelfLayout.GRID) ShelfLayout.LIST else ShelfLayout.GRID) },
                                modifier = Modifier.size(36.dp).testTag("shelf-layout").semantics {
                                    stateDescription = if (state.layout == ShelfLayout.GRID) "网格视图" else "列表视图"
                                    contentDescription = if (state.layout == ShelfLayout.GRID) "切换列表视图" else "切换网格视图"
                                }) {
                                LucideIcon(if (state.layout == ShelfLayout.GRID) R.drawable.lucide_list else R.drawable.lucide_grid_2x2,
                                    Modifier.size(20.dp))
                            }
                        }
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomClearance),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item(key = "heading", span = { GridItemSpan(maxLineSpan) }) {
                val headingModifier = when {
                    state.loading && state.showLoading -> Modifier.testTag("shelf-loading")
                    state.errors.isNotEmpty() -> Modifier.testTag("shelf-error")
                    else -> Modifier
                }
                Column(headingModifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!isRoot) SettingsHeading(when {
                        searchMode -> "本机书目搜索"
                        section == ShelfSection.HISTORY -> "阅读记录"
                        else -> "全部书目"
                    }, "", back, actions = {
                        ReferenceActionsButton("书目操作", { panel = "more" }, Modifier.testTag("shelf-page-actions"))
                    }) else {
                        ReferencePageHeader("我的书库") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                ReferenceCircleActionButton(R.drawable.lucide_plus, "添加书目", { panel = "add" }, tag = "shelf-add")
                                ReferenceMoreButton("设置", "shelf-more", settings)
                            }
                        }
                    }
                }
            }
            // Keep these structural keys in both modes so book anchors do not change.
            if (isRoot) {
                item(key = "continue", span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("继续阅读", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                            Row(Modifier.testTag("shelf-history").clip(RoundedCornerShape(10.dp))
                                .clickable(role = Role.Button) { list(ShelfSection.HISTORY) }
                                .semantics { contentDescription = "阅读记录" }.padding(6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text("记录", style = MaterialTheme.typography.labelLarge, color = ReadingSurfaceStyle.muted)
                                Spacer(Modifier.width(2.dp))
                                SettingsChevron(modifier = Modifier.size(14.dp))
                            }
                        }
                        when {
                            recent.isNotEmpty() -> LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                itemsIndexed(recent, key = { _, book -> book.stableKey }) { index, book ->
                                    ContinueCover(book, model, open, read, Modifier.testTag(
                                        if (index == 0) "shelf-continue" else "shelf-continue-${index + 1}"))
                                }
                            }
                            state.loading -> ContinuePlaceholders()
                            else -> Surface(shape = RoundedCornerShape(14.dp), color = ReadingSurfaceStyle.action,
                                border = ReadingSurfaceStyle.border) {
                                Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(start = 14.dp, end = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    if (state.errors.isNotEmpty()) {
                                        Text("暂时无法读取阅读记录", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.error)
                                        TextButton(onClick = feedbackAttempt(model::refresh)) { Text("重试") }
                                    } else {
                                        Text("还没有阅读记录", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                            color = ReadingSurfaceStyle.muted)
                                        TextButton({ list(ShelfSection.ALL) }) { Text("查看全部") }
                                    }
                                }
                            }
                        }
                    }
                }
            } else item(key = "query", span = { GridItemSpan(maxLineSpan) }) {
                LibraryQueryField(query, { query = it }, "shelf-query", searchField.placeholder)
            }
            stickyHeader(key = "collection-heading") { collectionHeader() }
            if (state.loading && state.books.isEmpty()) item(key = "read-layout", span = { GridItemSpan(maxLineSpan) }) {
                ReadLayoutPlaceholder(detail = false, columns = columns)
            }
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
            val datedBooks = if (section == ShelfSection.HISTORY && state.sort == ShelfSort.RECENT)
                books.groupBy { readingDay(it) } else mapOf("" to books)
            datedBooks.forEach { (day, rows) ->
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
                if (informationState.running) PanelAction("作品资料进度 · ${informationState.processed}/${informationState.total}") { panel = "information" }
                if (public) PanelAction("导入本地 CBZ") { run(addCbz) }
                PanelAction("从图源导入") { run(sources) }
                if (public) PanelAction("本地文件管理") { run(localLibrary) }
                PanelAction("在线书目管理") { run(onlineLibrary) }
                PanelAction("自定义分组") { run(groups) }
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
                            SettingsFilterChip(favoritesOnly, { favoritesOnly = !favoritesOnly }, enabled = !state.batchBusy,
                                label = { Text("仅收藏") })
                        }
                    }
                    if (filter == ShelfFilter.READ) Text("本地读到末页计为已读；在线总量未知时计为在读。",
                        style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
                    ShelfFilterSection("排序依据") {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ShelfSort.entries.forEach { value ->
                                SettingsFilterChip(state.sort == value, { model.sort(value) }, enabled = !state.batchBusy,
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
                if (informationState.running) PanelAction("作品资料进度 · ${informationState.processed}/${informationState.total}") { panel = "information" }
                if (!isRoot) PanelAction("添加书目") { panel = "add" }
                if (!searchMode) PanelAction("搜索") { run(search) }
                if (section != ShelfSection.ALL) PanelAction("全部书目") { run { list(ShelfSection.ALL) } }
                if (section != ShelfSection.HISTORY) PanelAction("阅读记录") { run { list(ShelfSection.HISTORY) } }
                PanelAction("自定义分组") { run(groups) }
                PanelAction("筛选与排序") { panel = "filters" }
                PanelAction("设置") { run(settings) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShelfReadingFilters(filter: ShelfFilter, select: (ShelfFilter) -> Unit, enabled: Boolean = true) {
    val container = Modifier.fillMaxWidth().testTag("shelf-reading-filters")
    fun filterModifier(value: ShelfFilter) = Modifier.testTag("shelf-filter-${value.name}")
        .semantics { role = Role.Button; selected = filter == value }
    if (LocalDensity.current.fontScale >= 1.35f) {
        FlowRow(container, horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            shelfFilterOrder.forEach { value ->
                SettingsFilterChip(filter == value, { select(value) }, label = { Text(value.label) },
                    modifier = filterModifier(value), enabled = enabled)
            }
        }
        return
    }
    Surface(container, shape = RoundedCornerShape(13.dp), color = ReadingSurfaceStyle.action) {
        Box(Modifier.padding(3.dp)) {
            ShelfFilterIndicator(filter, Modifier.matchParentSize())
            Row(Modifier.fillMaxWidth()) {
                shelfFilterOrder.forEach { value ->
                    val active = filter == value
                    Box(filterModifier(value).weight(1f).height(36.dp).clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = enabled, role = Role.Button) { select(value) },
                        contentAlignment = Alignment.Center) {
                        Text(value.label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium),
                            color = referenceStateColor(if (active) MaterialTheme.colorScheme.onSurface else ReadingSurfaceStyle.muted))
                    }
                }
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
        Text(label, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Start)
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
    val updateStatus = shelfUpdateStatus(book.information, book.chapterId, book.online)
    val statusText = if (!book.available) (if (book.online) "来源失效" else "副本缺失") else null
    val readingLabel = shelfReadingLabel(if (book.hasProgress && !book.validProgress) "进度待核对" else book.status.label,
        book.information, book.chapterId, book.online)
    @Composable fun Cover(modifier: Modifier, grid: Boolean) {
        Box(modifier) {
            ShelfCover(book, model, Modifier.fillMaxSize())
            if (selecting) {
                if (checked) Box(Modifier.matchParentSize().border(2.dp, MaterialTheme.colorScheme.primary, ReadingSurfaceStyle.coverShape))
                ShelfSelectionBadge(checked, Modifier.align(Alignment.TopEnd).padding(6.dp))
            } else if (grid && updateStatus.newerChapters) {
                CoverCornerBadge(updateStatus.newerCount?.let { "+$it" } ?: "新", accent = true,
                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp))
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("shelf-book-${book.stableKey}").then(details)) {
        if (row && maxWidth >= 240.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(ReadingSurfaceStyle.sideBookTitleGap),
                verticalAlignment = Alignment.CenterVertically) {
                Cover(Modifier.width(76.dp).aspectRatio(ReadingSurfaceStyle.bookCoverRatio), grid = false)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(book.title, style = ReadingSurfaceStyle.bookTitle, color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    ShelfUpdateLabel(book.information, book.chapterId, book.online)
                    Text(readingLabel, style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
                    if (statusText != null) Text(statusText, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
            }
        } else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Cover((if (row) Modifier.width(126.dp) else Modifier.fillMaxWidth()).aspectRatio(ReadingSurfaceStyle.bookCoverRatio), grid = true)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(book.title, style = ReadingSurfaceStyle.bookTitle, color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (statusText != null) BookMetadataLine(statusText, false)
                else ShelfUpdateLine(updateStatus, fallback = readingLabel)
            }
        }
    }
}

@Composable
private fun ShelfCover(book: ShelfBook, model: ShelfViewModel, modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop, integrated: Boolean = false) {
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
    CoverArtwork(bitmap?.takeIf { !private || active }, active && book.available && bitmap == null && !failed && !missing,
        when { !book.available -> "封面不可用"; !active -> "封面"; missing -> "暂无封面"; failed -> "封面加载失败"; else -> "正在加载封面" },
        modifier, retry = if (active && failed) ({ model.session.pageCovers().retry(book.key.sourceId, book.key.mangaId); attempt++ }) else null,
        description = "《${book.title}》封面", contentScale = contentScale, integrated = integrated)
}

private val continueWidth = 128.dp
private val continueTitleStyle
    @Composable get() = ReadingSurfaceStyle.bookTitle.copy(fontSize = 14.sp, lineHeight = 19.sp)

@Composable
private fun ContinuePlaceholders() {
    val titleHeight = with(LocalDensity.current) { continueTitleStyle.lineHeight.toDp() }
    Row(Modifier.fillMaxWidth().clipToBounds().wrapContentWidth(Alignment.Start, unbounded = true)
        .semantics { contentDescription = "正在读取阅读记录" }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(3) {
            Column(Modifier.width(continueWidth), verticalArrangement = Arrangement.spacedBy(ReadingSurfaceStyle.stackedBookTitleGap)) {
                ReadPlaceholder(Modifier.fillMaxWidth().aspectRatio(ReadingSurfaceStyle.bookCoverRatio), ReadingSurfaceStyle.coverShape)
                ReadPlaceholder(Modifier.fillMaxWidth(.85f).height(titleHeight))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContinueCover(book: ShelfBook, model: ShelfViewModel, open: (ShelfBook) -> Unit,
    read: (ShelfBook) -> Unit, modifier: Modifier) {
    Column(modifier.width(continueWidth).combinedClickable(
        role = Role.Button, onClickLabel = "继续阅读《${book.title}》", onClick = { read(book) },
        onLongClickLabel = "查看作品详情", onLongClick = { open(book) },
    ), verticalArrangement = Arrangement.spacedBy(ReadingSurfaceStyle.stackedBookTitleGap)) {
        Box(Modifier.width(continueWidth).aspectRatio(ReadingSurfaceStyle.bookCoverRatio)
            .readingCardShadow(ReadingSurfaceStyle.coverShape).clip(ReadingSurfaceStyle.coverShape)) {
            ShelfCover(book, model, Modifier.fillMaxSize(), integrated = true)
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC0B0D14))))
                .padding(start = 9.dp, end = 9.dp, top = 28.dp, bottom = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(book.pageCount?.let { "第${book.ordinal}/${it}页" } ?: "第${book.ordinal}页",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                book.ratio?.let { fraction ->
                    Box(Modifier.fillMaxWidth().height(3.5.dp).clip(ReadingSurfaceStyle.capsuleShape)
                        .background(Color.White.copy(alpha = .35f)).progressSemantics(fraction)) {
                        Spacer(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Color.White, ReadingSurfaceStyle.capsuleShape))
                    }
                }
            }
        }
        Text(book.title, style = continueTitleStyle, color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
