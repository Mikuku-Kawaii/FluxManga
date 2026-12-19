package com.flux.manga.ui.pages

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.flux.manga.data.CopyMangaEndpoint
import com.flux.manga.data.OnlineLibrary
import com.flux.manga.data.MangaCard
import com.flux.manga.session.WorldSession
import com.flux.manga.ui.navigation.DiscoverySection

@Composable
private fun discoveryFeedModel(session: WorldSession, sourceId: String, section: DiscoverySection): DiscoveryFeedModel {
    val app = LocalContext.current.applicationContext as Application
    val model: DiscoveryFeedModel = viewModel(key = "discovery-feed:$sourceId:${section.name}", factory = viewModelFactory {
        initializer { DiscoveryFeedModel(app, session, sourceId, section) }
    })
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    DisposableEffect(model, lifecycle) {
        if (lifecycle == Lifecycle.State.RESUMED) model.feed.start()
        onDispose { model.feed.leave() }
    }
    return model
}

@Composable
internal fun DiscoveryFeedSummary(session: WorldSession, sourceId: String, section: DiscoverySection,
    open: (String, String) -> Unit, sources: () -> Unit) {
    val model = discoveryFeedModel(session, sourceId, section)
    val state by model.feed.state.collectAsStateWithLifecycle()
    DiscoveryFeedStatus(model, state, section, sourceId, sources)
    if (state.cards.isNotEmpty()) {
        DiscoveryPreviewGrid(state.cards.take(6), { "${it.key.sourceId}:${it.key.mangaId}" }, maxColumns = 3) { card ->
            DiscoveryFeedBook(model.library, card, open)
        }
    }
}

@Composable
internal fun DiscoveryFeedList(session: WorldSession, sourceId: String, section: DiscoverySection,
    back: () -> Unit, sources: () -> Unit, open: (String, String) -> Unit) {
    val model = discoveryFeedModel(session, sourceId, section)
    val state by model.feed.state.collectAsStateWithLifecycle()
    val scroll = rememberLazyListState()
    if (state.cards.isNotEmpty()) DiscoveryFeedStatus(model, state, section, sourceId, sources)
    BookResultsLayout { columns ->
        ReferenceRefreshColumn(refreshing = state.busy, refresh = model.feed::refresh, refreshEnabled = !state.unsupported,
            modifier = Modifier.fillMaxSize().testTag("discovery-section-${section.name}"), state = scroll,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item("heading") {
                val subtitle = if (section == DiscoverySection.UPDATES && sourceId != CopyMangaEndpoint.SOURCE_ID)
                    "服务端最近更新的作品，不含新上架，作品资料修改也可能列入。"
                else "当前空间 · 图源提供的真实内容"
                SettingsHeading(section.title, subtitle, back, actions = {
                    if (sourceId != CopyMangaEndpoint.SOURCE_ID) TextButton(onClick = sources) { Text("图源设置") }
                })
            }
            if (state.cards.isEmpty()) item("empty") {
                DiscoveryFeedStatus(model, state, section, sourceId, sources, columns)
            }
            bookGridItems(state.cards, columns, { "${it.key.sourceId}:${it.key.mangaId}" }, warm = model.library::warmCover) {
                DiscoveryFeedBook(model.library, it, open)
            }
            item("pagination") {
                key(model) { SourceBrowsePagination(state, model.feed::more, "discovery-more", scroll, refresh = model.feed::refresh) }
            }
        }
    }
}

@Composable
internal fun DiscoveryFeedBook(library: OnlineLibrary, card: MangaCard, open: (String, String) -> Unit) {
    val chapter = homeUpdateChapter(card.latestChapter, null)
    DiscoveryGridBook(library, card, open, metadata = chapter ?: card.author, highlightMetadata = chapter != null)
}

@Composable
private fun DiscoveryFeedStatus(model: DiscoveryFeedModel, state: DiscoveryFeedState, section: DiscoverySection,
    sourceId: String, sources: () -> Unit, columns: Int = 3) {
    when {
        state.cards.isEmpty() && !state.busy && state.unsupported -> {
            ReferenceEmptyState("${discoverySourceName(sourceId)} 尚不支持${section.title}，可切换来源。",
                Modifier.testTag("discovery-unsupported")) {
                TextButton(onClick = sources) { Text("图源设置") }
            }
        }
        state.cards.isEmpty() && !state.attempted && !state.busy -> ReadLayoutPlaceholder(detail = false, columns = columns)
        else -> SourceBrowseStatus(state, model.feed::refresh, model.feed::cancel, "图源暂无${section.title}", columns)
    }
}
