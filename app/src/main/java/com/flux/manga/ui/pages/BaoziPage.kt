package com.flux.manga.ui.pages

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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.flux.manga.data.BaoziEndpoint
import com.flux.manga.session.WorldSession

@Composable
internal fun BaoziPage(session: WorldSession, back: () -> Unit, open: (String, String) -> Unit,
    mangaId: String? = null, sourceId: String = BaoziEndpoint.SOURCE_ID,
    history: SearchHistoryModel? = null, sources: () -> Unit = {}, read: ((String?) -> Unit)? = null, openTag: (String, String, String) -> Unit = { _, _, _ -> }, download: () -> Unit = {}, searchAuthor: ((String) -> Unit)? = null) {
    if (!com.flux.manga.data.isPublicBookSource(sourceId)) { ReferenceHeading("来源不可用", "请返回后重新选择来源", back); return }
    val app = LocalContext.current.applicationContext as Application
    val model: BaoziModel = viewModel(key = "baozi:$sourceId:$mangaId", factory = viewModelFactory { initializer { BaoziModel(app, session, mangaId, sourceId) } })
    LaunchedEffect(model) {
        if (mangaId == null && com.flux.manga.data.isPublicWebSource(sourceId) && model.submitted == null) model.search("")
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    DisposableEffect(model, lifecycle) {
        if (lifecycle == Lifecycle.State.RESUMED) model.start()
        onDispose { model.leave() }
    }
    val feed by model.feed.state.collectAsStateWithLifecycle()
    val detail by model.detail.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val scroll = rememberLazyListState()
    var previous by rememberSaveable { mutableStateOf(model.submitted) }
    LaunchedEffect(model.submitted) {
        if (previous != model.submitted) scroll.scrollToItem(0)
        previous = model.submitted
    }
    val requestFeedback = LocalRequestFeedback.current
    val submit: (String) -> Unit = { query ->
        requestFeedback?.beginAttempt()
        if (model.search(query)) { history?.query(query); history?.submit(sourceId, query); keyboard?.hide() }
    }
    if (mangaId == null && feed.cards.isNotEmpty()) {
        if (feed.unsupported) ToastEffect("此来源不支持当前查询", NoticeTone.INFO, busy = feed.busy)
        else ToastEffect(feed.error ?: feed.notice, if (feed.error != null) NoticeTone.ERROR else NoticeTone.INFO,
            busy = feed.busy, actionLabel = "重试", onAction = model.feed::refresh)
    }
    ReadRefreshErrorToast(detail.book != null, detail.busy, detail.error, model::refreshDetail)
    if (detail.book != null && detail.error == null) {
        ToastEffect(detail.book?.chapterError ?: detail.notice ?: detail.book?.metadata?.partialNotice,
            if (detail.book?.chapterError != null) NoticeTone.ERROR else NoticeTone.INFO,
            busy = detail.busy, actionLabel = "重试", onAction = model::refreshDetail)
    }
    BookResultsLayout(enabled = mangaId == null) { columns ->
        ReferenceRefreshColumn(refreshing = feed.busy || detail.busy,
            refresh = { if (mangaId == null) model.feed.refresh() else model.refreshDetail() },
            refreshEnabled = mangaId != null || model.submitted != null,
            modifier = Modifier.fillMaxSize().readingPageAmbientBackdrop().testTag(if (mangaId == null) "baozi-search" else "baozi-detail"),
            state = scroll, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (mangaId != null) 14.dp else 12.dp)) {
            item("heading") {
                if (mangaId == null) SettingsHeading("${discoverySourceName(sourceId)}搜索", "", back, actions = {
                    if (feed.busy && feed.cards.isNotEmpty()) TextButton(model.feed::cancel) { Text("取消请求") }
                }) else DetailHeading(back, actions = {
                    if (detail.busy && detail.book != null) TextButton(model::cancelDetail) { Text("取消请求") }
                })
            }
            if (mangaId == null && history != null) {
                item("query") {
                    ReferenceSubmitSearchField(history.query, history::query, "搜索作品", { submit(history.query) },
                        modifier = Modifier.fillMaxWidth().testTag("baozi-query"), submitEnabled = history.query.isNotBlank())
                    @Composable fun BrowseOptions() {
                        FilledTonalButton(onClick = feedbackAttempt({ submit("") }), shape = ReadingSurfaceStyle.capsuleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = ReadingSurfaceStyle.action,
                                contentColor = ReadingSurfaceStyle.accentInk),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp)) {
                            Text("浏览作品目录", style = MaterialTheme.typography.labelMedium)
                        }
                        Text(when (model.submitted) {
                            null -> "输入关键词搜索，留空可浏览目录。"
                            "" -> "按图源顺序显示作品目录。"
                            else -> "关键词：${model.submitted}"
                        }, style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        if (maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.35f) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { BrowseOptions() }
                        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically) { BrowseOptions() }
                    }
                }
                if (feed.cards.isEmpty() && model.submitted != null) item("status") {
                    SourceBrowseStatus(feed, model.feed::refresh, model.feed::cancel, "暂无匹配作品", columns)
                }
                bookGridItems(feed.cards, columns, { "${it.key.sourceId}:${it.key.mangaId}" }, warm = model.library::warmCover) { card -> DiscoveryGridBook(model.library, card, open) }
                item("more") {
                    key(model, model.submitted) {
                        SourceBrowsePagination(feed, model.feed::more, "baozi-more", scroll, "more")
                    }
                }
                item("history") { SearchHistoryPanel(history, sourceId, submit, sources) }
            } else if (mangaId != null) {
                if (!readContentLayout(detail.book != null, detail.busy, detail.error ?: detail.notice.takeIf { detail.book == null }, model::refreshDetail, detail = true, cancel = model::cancelDetail))
                    return@ReferenceRefreshColumn
                detail.book?.let { book ->
                    item("book") {
                        DetailHero(book.card.title, cover = {
                            OnlineCover(model.library, sourceId, mangaId, fillWidth = true, coverRatio = ReadingSurfaceStyle.detailArtworkRatio)
                        }, sourceName = discoverySourceName(sourceId),
                            updateLine = book.metadata.updatedAt?.takeIf(String::isNotBlank)?.let { updateDate(it, " 更新") }
                                ?.takeUnless { it == "日期未提供" }
                                ?: book.chapters?.lastOrNull()?.title?.takeIf(String::isNotBlank)?.let { "最新 $it" }) {
                            WorkMetadata(book.metadata, "$sourceId:$mangaId", searchAuthor, showUpdatedAt = false)
                        }
                    }
                    item("library") {
                        DetailActions(detail.favorite, detail.saving, toggleFavorite = model::favorite, download = download,
                            read = { read?.invoke(if (detail.hasProgress) null else book.chapters?.firstOrNull()?.id) },
                            canRead = read != null && (detail.hasProgress || !book.chapters.isNullOrEmpty()), hasProgress = detail.hasProgress,
                            description = book.description, descriptionIdentity = "$sourceId:$mangaId",
                            readingPosition = readingPosition(detail.progress, baoziChapterEntries(book.chapters.orEmpty())),
                            tags = {
                                WorkTags(book.tags?.map { it to it }, canOpen = {
                                    com.flux.manga.data.isPublicWebSource(sourceId) || it in com.flux.manga.data.BaoziCategories.tags
                                }) { id, name -> openTag(sourceId, id, name) }
                            })
                    }
                    val chapters = book.chapters
                    if (!chapters.isNullOrEmpty()) item("directory:$sourceId:$mangaId") {
                        RecordedDetailCatalog(session, sourceId, mangaId, baoziChapterEntries(chapters),
                            detail.progress?.chapterId, { read?.invoke(it) }, enabled = read != null)
                    } else item("chapters-heading") {
                        Text("章节目录", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                        when {
                            book.chapterError != null -> Text(book.chapterError, color = MaterialTheme.colorScheme.error)
                            chapters == null -> Text("此页面未提供可识别的章节目录")
                            else -> Text("图源目录暂无章节")
                        }
                        if (book.chapterError != null || chapters == null) {
                            TextButton(onClick = feedbackAttempt(model::refreshDetail), enabled = !detail.busy) { Text("重新读取目录") }
                        }
                    }
                }
            }
        }
    }
}
