package com.flux.manga.ui.pages

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.flux.manga.R
import com.flux.manga.data.*
import com.flux.manga.session.WorldSession
import com.flux.manga.ui.LucideIcon
import com.flux.manga.ui.navigation.PrototypeWorld
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class PicaUiState(val ready: Boolean = false, val busy: Boolean = false, val account: PicaAccount? = null, val autoLogin: Boolean = false,
    val source: String? = null, val query: String = "", val page: Int = 0, val next: Int? = null,
    val books: List<PicaBook> = emptyList(), val categories: List<String> = emptyList(), val history: List<String> = emptyList(),
    val book: PicaBook? = null, val chapters: List<PicaChapter> = emptyList(), val favorite: Boolean = false, val savingFavorite: Boolean = false,
    val progress: OnlineReadingProgress? = null, val message: String? = null, val error: Boolean = false, val detailError: String? = null) {
    val resume: String? get() = progress?.chapterId
}

internal class PicaModel(app: Application, private val session: WorldSession, private val selectedSource: String?) : AndroidViewModel(app) {
    private val blacklist = TagBlacklistFilter(app, session)
    private val identity = session.identity.value
    private val store = PicaStore(app, session)
    val recovery = session.picaAccount(app)
    private val data = WorldDataStore(app)
    val state = MutableStateFlow(PicaUiState())
    private var client: PicaClient? = null
    private val lock = Mutex()
    private var job: Job? = null
    private var retry: (() -> Unit)? = null
    private fun active() = identity.world == PrototypeWorld.NSFW && session.accepts(identity)
    private fun foreground() = active() && session.state.value.foreground
    init { refresh() }
    private suspend fun client(): PicaClient = lock.withLock {
        val account = store.account() ?: throw java.io.IOException("请先在图源管理登录 PicACG")
        if (selectedSource != null && selectedSource != account.source) throw java.io.IOException("请登录此作品所属的 PicACG 账号")
        if (!foreground()) throw CancellationException()
        client ?: PicaClient(session, account, viewModelScope, recovery).also { client = it }
    }
    private fun work(again: () -> Unit, preserve: Boolean = false, readingDetail: Boolean = false,
        savingFavorite: Boolean = false, action: suspend () -> Unit) {
        if (!foreground() || state.value.busy) return
        if (!preserve) retry = again
        state.update {
            it.copy(busy = true, savingFavorite = savingFavorite,
                message = if (preserve) it.message else null, error = preserve && it.error,
                detailError = if (preserve) it.detailError else null)
        }
        job = viewModelScope.launch {
            try { action(); ensureActive() }
            catch (_: CancellationException) { retry = again; if (active()) state.update { it.copy(message = "操作已停止，可重试", error = true, detailError = if (readingDetail) "操作已停止，可重试" else it.detailError) } }
            catch (error: Exception) { retry = again; if (active()) state.update { it.copy(message = picaFailure(error), error = true, detailError = if (readingDetail) picaFailure(error) else it.detailError) } }
            finally { if (active()) state.update { it.copy(busy = false, savingFavorite = false) } }
        }
    }
    fun refresh(): Unit = work(::refresh, preserve = state.value.ready) {
        val saved = store.saved(); val account = saved?.account; val source = selectedSource ?: account?.source
        if (account?.connectionId != state.value.account?.connectionId || source != state.value.source) {
            client?.close(); client = null; retry = null
            state.update { it.copy(books = emptyList(), categories = emptyList(), book = null, chapters = emptyList(), page = 0, next = null, progress = null, message = null, error = false, detailError = null) }
        }
        val history = if (source == null) emptyList() else data.worldData(identity.world, ::active) { it.history("online:$source") }
        val reading = state.value.book?.let { book -> data.worldData(identity.world, ::active) { dao ->
            val sourceId = requireNotNull(source)
            (dao.onlineBook(sourceId, book.id)?.favorite == true) to dao.onlineProgress(sourceId, book.id)
        } }
        state.update { it.copy(ready = true, account = account, autoLogin = saved?.login != null, source = source, history = history,
            favorite = reading?.first ?: it.favorite, progress = if (reading != null) reading.second else it.progress) }
    }
    fun stop() { job?.cancel(); client?.close(); client = null }
    fun retry() { retry?.invoke() }
    fun query(value: String) { state.update { it.copy(query = value.take(200), books = emptyList(), page = 0, next = null) } }
    fun browse(kind: String, value: String, page: Int = 1): Unit = work({ browse(kind, value, page) }) {
        val api = client()
        if (kind == "categories") {
            val rows = api.categories(); state.update { it.copy(categories = rows, message = if (rows.isEmpty()) "暂无分类" else null) }; return@work
        }
        val result = when (kind) {
            "search" -> { require(value.isNotBlank()); api.search(value.trim(), page) }
            "favorites" -> api.favorites(page)
            "category" -> api.catalog(value, page)
            "latest" -> api.catalog("", page)
            "rank" -> api.rank(value)
            else -> throw java.io.IOException("列表类型不受支持")
        }
        if (!active()) throw CancellationException()
        val filtered = if (kind == "favorites") TagFilteredItems(result.items, null)
            else blacklist.items(api.source, result.items, { it.id }, { it.title },
                { (it.tags + it.categories).takeIf { _ -> it.tagsKnown } })
        val books = filtered.items
        if (kind == "search") data.remember(identity.world, "online:${api.source}", value.trim(), ::active)
        val history = data.worldData(identity.world, ::active) { it.history("online:${api.source}") }
        state.update { it.copy(books = books.distinctBy { row -> row.id }, page = result.page, next = result.next, history = history,
            error = filtered.incomplete, message = filtered.notice ?: if (books.isEmpty()) "当前列表没有作品" else null) }
    }
    fun clearHistory(): Unit = work(::clearHistory) {
        data.clearHistory(identity.world, "online:${requireNotNull(state.value.source)}", ::active)
        state.update { it.copy(history = emptyList()) }
    }
    fun importPage() = importSelected(null)
    fun importSelected(ids: Set<String>?): Unit = work({ importSelected(ids) }) {
        val rows = state.value.books.filter { ids == null || it.id in ids }; val source = requireNotNull(state.value.source)
        val added = store.importPage(source, rows)
        state.update { it.copy(message = "新增 $added 本，保留已有 ${rows.size - added} 本；可继续读取其他页") }
    }
    fun detail(id: String, useRecent: Boolean = false): Unit = work({ detail(id) }, readingDetail = true) {
        val api = client()
        val cache = DetailPageCache(getApplication<Application>(), session, api.source, id)
        cache.decode(parse = ::picaDetail)?.takeIf { it.value.id == id }?.let { snapshot ->
            val cached = snapshot.value
            val reuse = useRecent && snapshot.recent
            val reading = data.worldData(identity.world, ::foreground) { it.detailReading(api.source, id, cached.title.takeIf { reuse }) }
            if (active()) state.update { it.copy(book = cached, favorite = reading.first, progress = reading.second) }
            if (reuse) return@work
        }
        val book = ContentRequests.run(api.source, ContentPriority.DETAIL) { api.detail(id) }
        require(book.id == id)
        val reading = data.worldData(identity.world, ::foreground) { it.detailReading(api.source, id, book.title) }
        state.update { it.copy(book = book, favorite = reading.first, progress = reading.second) }
        cache.write(detailJson(book))
        cache.information(detailInformation(book))
    }
    fun chapters(id: String, useRecent: Boolean = false): Unit = work({ chapters(id) }) {
        val api = client()
        val cache = DetailPageCache(getApplication<Application>(), session, api.source, id)
        cache.decode("chapters", ::picaChapters)?.let { snapshot ->
            if (foreground()) state.update { it.copy(chapters = snapshot.value) }
            if (useRecent && snapshot.recent && snapshot.value.isNotEmpty()) return@work
        }
        val fetched = ContentRequests.run(api.source, ContentPriority.DETAIL) { api.allChapters(id) }
        val rows = (fetched + state.value.chapters).distinctBy { it.order }.sortedBy { it.order }
        if (active()) state.update { it.copy(chapters = rows, message = if (rows.isEmpty()) "暂无章节" else null) }
        cache.write(picaChaptersJson(rows), "chapters")
    }
    fun favorite() {
        val book = state.value.book ?: return; val value = !state.value.favorite
        work(::favorite, savingFavorite = true) { store.remember(requireNotNull(state.value.source), book, value)
            state.update { it.copy(favorite = value, message = "本机收藏已更新，未修改网站收藏") } }
    }
    fun importWebToken(token: String, connected: () -> Unit): Unit = work({
        state.update { it.copy(message = "请确认网页会话后再次点击导入", error = true) }
    }) {
        saveWebAccount(token)
        if (foreground()) connected()
    }
    suspend fun connectWebAccount(token: String) {
        if (!foreground()) throw CancellationException()
        if (state.value.busy) throw java.io.IOException("账号正在处理请求，请稍后连接")
        state.update { it.copy(busy = true, message = null, error = false) }
        try { saveWebAccount(token) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { throw java.io.IOException(picaFailure(failure)) }
        finally { if (active()) state.update { it.copy(busy = false) } }
    }
    private suspend fun saveWebAccount(token: String) {
        val account = PicaClient(session, null, viewModelScope).use { it.verifyToken(token) }
        currentCoroutineContext().ensureActive()
        if (!foreground()) throw CancellationException()
        recovery.activate(account)
        val saved = requireNotNull(store.saved())
        currentCoroutineContext().ensureActive()
        if (!foreground()) throw CancellationException()
        client?.close(); client = null; retry = null
        if (foreground()) {
            state.update { PicaUiState(ready = true, busy = true, account = saved.account, autoLogin = saved.login != null, source = account.source,
                message = "网页会话已验证，可读取收藏和浏览作品") }
        }
    }
    fun logout(): Unit = work(::logout) {
        recovery.forget(logout = true); client?.close(); client = null
        state.update { PicaUiState(ready = true, busy = true, message = "已退出；原有书库和进度保留") }
    }
    suspend fun setAutoLogin(username: String, password: String) {
        if (!foreground()) throw CancellationException()
        if (state.value.busy) throw java.io.IOException("请等待当前请求完成")
        state.update { it.copy(busy = true, message = null, error = false) }
        try {
            recovery.configure(username, password)
            val saved = requireNotNull(store.saved())
            if (foreground()) state.update { it.copy(account = saved.account, autoLogin = true, message = "已开启自动登录") }
        } finally { if (active()) state.update { it.copy(busy = false) } }
    }
    fun disableAutoLogin(): Unit = work(::disableAutoLogin) {
        recovery.forget(logout = false)
        state.update { it.copy(autoLogin = false, message = "已关闭自动登录，当前账号会话保留") }
    }
    private val covers = OnlineBookInformationStore(data, session)
    suspend fun cover(source: String, book: PicaBook): android.graphics.Bitmap {
        if (source != state.value.source) throw CancellationException()
        return covers.coverOrLoad(source, book.id) {
            val api = client()
            if (api.source != source) throw CancellationException()
            picaCover(data, session, api, book.id, book)
        }
    }
    override fun onCleared() { stop(); data.clearMemory() }
}

@Composable private fun picaModel(session: WorldSession, source: String? = null): PicaModel {
    val app = LocalContext.current.applicationContext as Application
    val model: PicaModel = viewModel(factory = viewModelFactory { initializer { PicaModel(app, session, source) } })
    val owner = LocalLifecycleOwner.current
    val lifecycle by owner.lifecycle.currentStateFlow.collectAsState()
    LaunchedEffect(lifecycle) { if (lifecycle == Lifecycle.State.RESUMED) model.refresh() }
    DisposableEffect(model, owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) model.stop() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); model.stop() }
    }
    return model
}
@Composable private fun PicaFeedback(model: PicaModel, state: PicaUiState) {
    ToastEffect(state.message, if (state.error) NoticeTone.ERROR else NoticeTone.INFO, busy = state.busy,
        actionLabel = if (state.error) "重试" else null, onAction = model::retry)
}
@Composable internal fun PicaSettingsPage(session: WorldSession, back: () -> Unit, browse: (String, String) -> Unit) {
    val model = picaModel(session); val state by model.state.collectAsStateWithLifecycle()
    val recovery by model.recovery.state.collectAsStateWithLifecycle()
    var webLogin by remember { mutableStateOf(false) }
    var autoLogin by remember { mutableStateOf(false) }
    val navigation = rememberSourceSettingsNavigation(back)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    LaunchedEffect(lifecycle) { if (!lifecycle.isAtLeast(Lifecycle.State.STARTED)) { webLogin = false; autoLogin = false } }
    PicaFeedback(model, state)
    if (navigation.section == SourceSettingsSection.ACCOUNT && state.account != null) {
        ToastEffect(recovery.notice, NoticeTone.ERROR, busy = recovery.busy)
    }
    LazyColumn(Modifier.fillMaxSize().imePadding(), state = navigation.scroll, contentPadding = SettingsPagePadding, verticalArrangement = SettingsSectionSpacing) {
        item {
            SettingsHeading(navigation.title("PicACG"), "", navigation::back, actions = {
                if (state.busy) SettingsTextButton(model::stop) { Text("取消请求") }
            })
        }
        sourceSettingsOverview(navigation,
            account = if (!state.ready) "账号状态待读取" else state.account?.let { "已保存会话 · ${it.name}" } ?: "未登录",
            imports = { browse("favorites", "") }, importSummary = "全部收藏或逐页选择导入",
            importEnabled = state.ready && !state.busy && state.account != null)
        if (navigation.section == SourceSettingsSection.OVERVIEW) item("source-network") { SourceNetworkSettings(session, com.flux.manga.data.SourceKind.PICA) }
        if (navigation.section == SourceSettingsSection.ACCOUNT) item { SettingsPanel {
            AccountSummary(when {
                !state.ready -> if (state.busy) "正在读取账号…" else "账号状态待核对"
                state.account != null -> "已保存登录会话"
                else -> "未登录 · 请先连接账号"
            }, "云收藏", state.account?.name.orEmpty())
            AccountWebButton(state.ready && !state.busy) { webLogin = true }
            if (state.account != null) {
                Text(if (recovery.busy) "正在恢复登录…" else if (state.autoLogin) "自动登录已开启" else "自动登录未设置",
                    style = MaterialTheme.typography.bodySmall)
                SettingsTextButton({ autoLogin = true }, enabled = !state.busy) { Text("设置自动登录") }
                if (state.autoLogin) SettingsTextButton(model::disableAutoLogin, enabled = !state.busy) { Text("关闭自动登录") }
            }
            if (state.account != null) SettingsTextButton(model::logout, enabled = !state.busy) { Text("退出登录 · 保留书库") }
        } }
        if (navigation.section == SourceSettingsSection.ACCOUNT) item("library-import") { SourceLibraryImportCard("全部云收藏或逐页选择导入；已有书目与阅读进度保留。",
            state.ready && state.account != null, state.busy, "import-pica-library", { browse("favorites", "") }) }
        if (navigation.section == SourceSettingsSection.OVERVIEW) item { SettingsGroup("浏览") {
            SettingsRow("搜索作品", "", "pica-settings-search", SettingsSymbol.SOURCES,
                feedbackAttempt({ browse("search", "") }), enabled = state.account != null && !state.busy)
            SettingsDivider()
            SettingsRow("分类目录", "", "pica-settings-categories", SettingsSymbol.GROUPS,
                { browse("categories", "") }, enabled = state.account != null && !state.busy)
            SettingsDivider()
            SettingsRow("热门榜单", "", "pica-settings-rank", SettingsSymbol.READING,
                { browse("rank", "H24") }, enabled = state.account != null && !state.busy)
        } }

    }
    if (webLogin) AccountWebLogin(PicaWebSite, session = session, passwordScope = "picacg", close = { webLogin = false },
        autoConnectKey = { page, _, _ -> page.picaToken() },
        connect = { page, _, _ -> model.connectWebAccount(page.picaToken()) },
        afterConnected = { browse("favorites", "") })
    if (autoLogin) PicaAutoLoginDialog(model) { autoLogin = false }
}

@Composable private fun PicaAutoLoginDialog(model: PicaModel, close: () -> Unit) {
    // Credentials are transient Compose state, never SavedStateHandle / rememberSaveable.
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text("设置自动登录") },
        properties = androidx.compose.ui.window.DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
        text = {
            Column(Modifier.imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("填写当前 PicACG 账号。验证成功后加密保存，登录过期时自动重登；退出账号会删除这些凭据。")
                SettingsTextField(username, { username = it.take(256) }, label = { Text("账号") }, singleLine = true, enabled = !busy)
                SettingsTextField(password, { password = it.take(4096) }, label = { Text("密码") }, singleLine = true, enabled = !busy,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }, confirmButton = {
            SettingsTextButton(enabled = !busy && username.isNotBlank() && password.isNotEmpty(), onClick = {
                busy = true; error = null
                scope.launch {
                    try { model.setAutoLogin(username, password); password = ""; close() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = picaFailure(failure) }
                    finally { busy = false }
                }
            }) { Text(if (busy) "正在验证…" else "验证并保存") }
        }, dismissButton = { SettingsTextButton(close, enabled = !busy) { Text("取消") } })
}

@Composable
internal fun PrivateBrowseHeading(title: String, heading: String?, settingsTag: String, back: () -> Unit,
    busy: Boolean, cancel: () -> Unit) {
    @Composable fun Cancel() {
        if (busy) IconButton(onClick = cancel, modifier = Modifier.semantics { contentDescription = "取消请求" }) {
            LucideIcon(R.drawable.lucide_x, Modifier.size(18.dp))
        }
    }
    if (heading == null) SettingsHeading(title, "", back, actions = { Cancel() })
    else ReferencePageHeader(heading) {
        Cancel()
        ReferenceMoreButton("设置", settingsTag, back)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun PicaBrowsePage(session: WorldSession, back: () -> Unit, settings: () -> Unit, open: (String, String) -> Unit,
    list: (String, String, String?) -> Unit, kind: String = "search", initial: String = "", source: String? = null,
    heading: String? = null, bottom: Dp = 24.dp, visits: (() -> Unit)? = null, library: (() -> Unit)? = null) {
    val model = picaModel(session, source); val state by model.state.collectAsStateWithLifecycle()
    var initialized by remember(model, state.account, state.source) { mutableStateOf(false) }
    LaunchedEffect(state.ready, state.busy, state.account, state.source) {
        if (state.ready && !state.busy && state.account != null && !initialized) {
            initialized = true
            if (state.page == 0 && state.categories.isEmpty()) {
                if (kind != "search") model.browse(kind, initial)
                else if (initial.isNotBlank() && state.query.isBlank()) { model.query(initial); model.browse(kind, initial) }
            }
        }
    }
    val label = when (kind) { "favorites" -> "PicACG 书库导入"; "categories" -> "分类目录"; "category" -> initial; "rank" -> "热门榜单"; "latest" -> "最新作品"; else -> "搜索漫画" }
    val favoritesImport = rememberPrivateFavoritesImport(session, if (kind == "favorites" && state.account != null && state.source == state.account?.source) state.source else null)
    val informationModel = if (favoritesImport != null) rememberBookInformation(session, state.source) else null
    if (kind == "favorites") {
        PrivateCollectionImportPage(session, state.source, "PicACG", state.account != null,
            state.books.map { ImportBook(it.id, it.id, it.title, it.author) }, state.busy, state.message, state.error,
            favoritesImport, informationModel, back, settings, { id -> state.source?.let { open(it, id) } }, library,
            refresh = { model.browse("favorites", initial, state.page.coerceAtLeast(1)) }, stop = model::stop,
            importSelected = { model.importSelected(it) }, pagination = { enabled -> FlowRow {
                if (state.page > 1) TextButton({ model.browse("favorites", initial, state.page - 1) }, enabled = enabled) { Text("上一页") }
                state.next?.let { next -> TextButton({ model.browse("favorites", initial, next) }, enabled = enabled) { Text("下一页") } }
            } }, cover = { entry -> state.source?.let { source ->
                val book = state.books.first { it.id == entry.key }
                PrivateSourceCover(session, source, book.id, book.title) { model.cover(it, book) }
            } })
        return
    }
    PicaFeedback(model, state)
    BookResultsLayout { columns ->
        ReferenceRefreshColumn(refreshing = state.busy, refresh = {
            model.browse(kind, if (kind == "search") state.query else initial, state.page.coerceAtLeast(1))
        }, refreshEnabled = state.ready && state.account != null && (kind != "search" || state.query.isNotBlank()),
            modifier = Modifier.fillMaxSize().readingPageAmbientBackdrop().imePadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { PrivateBrowseHeading(label, heading, "pica-root-settings", back, state.busy, model::stop) }
            item { TextButton(settings) { Text(if (state.account == null) "登录 PicACG" else "图源管理与账号") } }
            if (kind == "search") item {
                ReferenceSubmitSearchField(state.query, model::query, "作品、作者或标签关键词", { model.browse("search", state.query) },
                    inputEnabled = !state.busy, submitEnabled = state.ready && state.account != null && state.query.isNotBlank())
                if (state.page == 0) FlowRow(itemVerticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { state.history.forEach { text -> TextButton(feedbackAttempt({ model.query(text); model.browse("search", text) }), enabled = !state.busy) { Text(text) } } }
                if (state.page == 0 && state.history.isNotEmpty()) TextButton(model::clearHistory, enabled = !state.busy) { Text("清空当前账号搜索历史") }
            }
            if (heading != null) item { FlowRow(itemVerticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                TextButton({ list("latest", "", state.source) }) { Text("最新作品") }
                TextButton({ list("categories", "", state.source) }) { Text("分类") }
                TextButton({ list("rank", "H24", state.source) }) { Text("榜单") }
                TextButton({ list("favorites", "", state.source) }) { Text("云收藏") }
                visits?.let { TextButton(it) { Text("最近浏览") } }
            } }
            if (kind == "rank") item { FlowRow(itemVerticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { listOf("H24" to "24 小时", "D7" to "7 天", "D30" to "30 天").forEach { (value, text) ->
                SettingsFilterChip(initial == value, { list("rank", value, state.source) }, label = { Text(text) })
            } } }
            if (kind != "search") item {
                TextButton({ model.browse(kind, initial, state.page.coerceAtLeast(1)) }, enabled = state.ready && state.account != null && !state.busy) { Text("刷新当前列表") }
            }
            items(state.categories, key = { "category:$it" }) { category -> TextButton({ list("category", category, state.source) }) { Text(category) } }
            val coverSource = state.source
            bookGridItems(state.books, columns, { it.id }, warm = { book -> coverSource?.let { model.cover(it, book) } }) { book ->
                BookResultCard(book.title, grid = kind != "favorites", metadata = book.author, cover = {
                    PrivateSourceCover(session, requireNotNull(state.source), book.id, book.title) { model.cover(it, book) }
                }, open = { open(requireNotNull(state.source), book.id) })
            }
            if (state.page > 0) item {
                Text("第 ${state.page} 页 · 本页 ${state.books.size} 本")
                val query = if (kind == "search") state.query else initial
                if (state.page > 1) TextButton({ model.browse(kind, query, state.page - 1) }, enabled = !state.busy) { Text("上一页") }
                state.next?.let { next -> ReferenceButton({ model.browse(kind, query, next) }, enabled = !state.busy) { Text("下一页") } }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun PicaDetailPage(session: WorldSession, source: String, id: String, back: () -> Unit,
    read: (String) -> Unit, list: (String, String) -> Unit, download: () -> Unit = {}, searchAuthor: ((String) -> Unit)? = null) {
    val model = picaModel(session, source); val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.ready, state.account) { if (state.ready && state.book == null) model.detail(id, useRecent = true) }
    var requestedChapters by remember(model, id, state.account?.connectionId) { mutableStateOf(false) }
    var refreshChapters by remember(model, id, state.account?.connectionId) { mutableStateOf(false) }
    val refreshDetail: () -> Unit = {
        refreshChapters = true
        model.detail(id)
    }
    // The model serializes its requests. Start the directory read once the detail request finishes.
    LaunchedEffect(state.book, state.busy, refreshChapters) {
        if (state.book == null || state.busy || model.state.value.busy) return@LaunchedEffect
        val force = refreshChapters
        refreshChapters = false
        if ((force && state.detailError == null) || (!requestedChapters && state.chapters.isEmpty())) {
            requestedChapters = true
            model.chapters(id, useRecent = !force)
        }
    }
    val refreshing = state.busy && !state.savingFavorite
    ReadRefreshErrorToast(state.book != null, refreshing, state.detailError, refreshDetail)
    if (state.book != null && state.detailError == null) PicaFeedback(model, state)
    ReferenceRefreshColumn(modifier = Modifier.fillMaxSize().readingPageAmbientBackdrop(), refreshing = refreshing,
        refresh = refreshDetail, refreshEnabled = !state.savingFavorite,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            DetailHeading(back, actions = {
                if (refreshing && state.book != null) TextButton(model::stop) { Text("取消请求") }
            })
        }
        if (!readContentLayout(state.book != null, state.busy, state.detailError ?: state.message.takeIf { state.error && state.book == null }, refreshDetail, detail = true, cancel = model::stop)) {
            item("offline-entry") { TextButton(download) { Text("加密下载与离线章节") } }
            return@ReferenceRefreshColumn
        }
        state.book?.let { book ->
            val entries = state.chapters.map {
                DetailCatalogEntry(it.order.toString(), chapterTitle(it.title, it.order), ordinal = it.order)
            }
            item("hero") {
                DetailHero(book.title, cover = {
                    PrivateSourceCover(session, source, book.id, book.title,
                        coverRatio = ReadingSurfaceStyle.detailArtworkRatio) { model.cover(it, book) }
                }, sourceName = discoverySourceName(source), updateLine = listOfNotNull(
                    if (book.finished) "已完结" else "连载中",
                    book.updatedAt.takeIf(String::isNotBlank)?.let { updateDate(it, " 更新") }?.takeUnless { it == "日期未提供" }
                ).joinToString(" · ")) {
                    DetailAuthors(listOf(book.author, book.artist).map { it to it }, searchAuthor)
                }
            }
            item("actions") {
                val target = state.resume ?: entries.firstOrNull()?.id
                DetailActions(state.favorite, state.savingFavorite, favoriteEnabled = !state.busy,
                    toggleFavorite = model::favorite, download = download,
                    read = { target?.let(read) }, canRead = target != null, hasProgress = state.resume != null,
                    description = book.description, descriptionIdentity = "$source:${book.id}",
                    readingPosition = readingPosition(state.progress, entries,
                        hasMoreChapters = (book.chapterCount ?: 0) > 1) { index -> state.chapters[index].order },
                    tags = {
                        WorkTags(book.categories.map { it to "category:$it" } + book.tags.map { it to "search:$it" }) { value, _ ->
                            list(value.substringBefore(':'), value.substringAfter(':'))
                        }
                    })
            }
            if (entries.size != 1 && (entries.isNotEmpty() || refreshing)) item("directory:$source:$id") {
                RecordedDetailCatalog(session, source, id, entries, state.resume, read, busy = refreshing)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun PrivateDiscoveryPage(session: WorldSession, tags: Boolean, bottom: Dp, settings: () -> Unit,
    jmSettings: () -> Unit, picaSettings: () -> Unit, open: (String, String) -> Unit,
    picaList: (String, String, String?) -> Unit, visits: () -> Unit, ehSettings: () -> Unit = {}, ehFavorites: () -> Unit = {}, exSettings: () -> Unit = {}, exFavorites: () -> Unit = {}, galleryTags: (Boolean) -> Unit = {}) {
    var selected by rememberSaveable { mutableStateOf("jm") }
    Column(Modifier.fillMaxSize()) {
        FlowRow(itemVerticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsFilterChip(selected == "jm", { selected = "jm" }, label = { Text("JMComic") })
            SettingsFilterChip(selected == "pica", { selected = "pica" }, label = { Text("PicACG") })
            SettingsFilterChip(selected == "eh", { selected = "eh" }, label = { Text("E-Hentai") })
            SettingsFilterChip(selected == "ex", { selected = "ex" }, label = { Text("ExHentai") })
        }
        Box(Modifier.weight(1f)) {
            if (selected == "jm") JmBrowsePage(session, settings, jmSettings, open, bottom = bottom, heading = if (tags) "标签搜索" else "首页", visits = visits)
            else if (selected == "pica") PicaBrowsePage(session, settings, picaSettings, open, picaList, kind = if (tags) "categories" else "search", heading = if (tags) "分类" else "首页", bottom = bottom, visits = visits)
            else if (selected == "ex") EhBrowsePage(session, settings, exSettings, open, heading = if (tags) "标签搜索" else "首页", bottom = bottom, favoritesPage = exFavorites, visits = visits, site = GallerySite.EX, tags = { galleryTags(true) })
            else EhBrowsePage(session, settings, ehSettings, open, heading = if (tags) "标签搜索" else "首页", bottom = bottom, favoritesPage = ehFavorites, visits = visits, tags = { galleryTags(false) })
        }
    }
}
