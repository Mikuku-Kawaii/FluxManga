package com.flux.manga.ui.pages

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.flux.manga.R
import com.flux.manga.core.SourceContinuation
import com.flux.manga.ui.LucideIcon

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun CompactFeedFeedback(controller: AggregateSearchController, state: AggregateSearchState, feeds: List<ResultFeed>, sources: () -> Unit,
    showAction: Boolean = true, loadingLabel: String = "正在加载…", retainedLabel: String? = null, cancelSource: String? = null,
    onOpenStatus: (() -> Unit)? = null) {
    var showStatus by remember(controller) { mutableStateOf(false) }
    if (showStatus) MixedSourceStatusDialog(controller, state, feeds, sources, { showStatus = false })
    val issues = feeds.filter { state.results[it.id]?.hasIssue == true }
    if (issues.isNotEmpty()) {
        val failed = issues.filter { state.results[it.id]?.let { r -> r.error != null || r.appendError != null } == true }.distinctBy { it.sourceId }.size
        val interrupted = issues.filter { state.results[it.id]?.notice != null }.distinctBy { it.sourceId }.size
        val unsupported = issues.filter { state.results[it.id]?.unsupported == true }.distinctBy { it.sourceId }.size
        val summary = listOfNotNull(
            "$failed 个图源加载失败".takeIf { failed > 0 },
            "$interrupted 个图源有加载提示".takeIf { interrupted > 0 },
            "$unsupported 个图源不支持此查询".takeIf { unsupported > 0 },
            retainedLabel?.takeIf { issues.any { feed -> state.results[feed.id]?.let { it.error != null && it.cards.isNotEmpty() } == true } },
        ).joinToString(" · ")
        ToastEffect(summary, if (failed > 0) NoticeTone.ERROR else NoticeTone.INFO, busy = state.busy,
            actionLabel = if (showAction) "查看详情" else null,
            onAction = onOpenStatus ?: { showStatus = true })
    }
}

@Composable
internal fun CompactFeedAction(controller: AggregateSearchController, state: AggregateSearchState, feeds: List<ResultFeed>, sources: () -> Unit) {
    val showStatusAction = feeds.any { state.results[it.id]?.let { r -> r.hasIssue || r.busy } == true }
    var expanded by remember(controller) { mutableStateOf(false) }
    if (showStatusAction) IconButton(onClick = { expanded = true }, modifier = Modifier.size(42.dp)
        .semantics { contentDescription = "查看来源状态与重试" }) {
        LucideIcon(R.drawable.lucide_info, Modifier.size(17.dp), ReadingSurfaceStyle.muted)
    }
    if (expanded) MixedSourceStatusDialog(controller, state, feeds, sources, { expanded = false })
}

@Composable
internal fun BaoziBrowserHelp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val feedback = LocalRequestFeedback.current
    TextButton(onClick = {
        try { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
            android.net.Uri.parse(com.flux.manga.data.BaoziEndpoint.PUBLIC_URL))) }
        catch (_: android.content.ActivityNotFoundException) { feedback?.beginAttempt(); feedback?.show("未找到可打开网站的浏览器") }
    }) { Text("在浏览器打开包子漫画") }
    Text("如需官网验证，请到图源设置使用应用内网页登录并连接账号，再返回刷新。外部浏览器的会话无法接回。", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A tag can have several independent requests at one source. Only the display filter groups them. */
internal data class ResultFeed(val id: String, val sourceId: String) {
    val title get() = discoverySourceName(sourceId)
}

internal fun resultFeedTitle(feed: ResultFeed, feeds: List<ResultFeed>): String {
    val siblings = feeds.filter { it.sourceId == feed.sourceId }
    return if (siblings.size <= 1) feed.title else "${feed.title} · 标签 ${siblings.indexOf(feed) + 1}"
}

internal fun resultScope(feeds: List<ResultFeed>, selected: String?): List<ResultFeed> =
    if (feeds.any { it.sourceId == selected }) feeds.filter { it.sourceId == selected } else feeds

internal fun resultFeedComplete(result: DiscoveryFeedState) = result.loaded && !result.busy &&
    !result.unsupported && result.error == null && result.appendError == null && result.notice == null &&
    result.next !is SourceContinuation.Next

internal val DiscoveryFeedState.hasIssue get() = error != null || appendError != null || notice != null || unsupported

internal fun hasMixedFeedback(state: AggregateSearchState) = state.busy || state.results.values.any { it.hasIssue }

internal fun AggregateSearchState.pending(feeds: List<ResultFeed>) = feeds.any { results[it.id]?.attempted != true }

private fun resumeNextPage(result: DiscoveryFeedState) = result.appendError != null ||
    (result.notice != null && result.loaded && result.error == null && result.next is SourceContinuation.Next)

@Composable
internal fun ResultSourceFilter(feeds: List<ResultFeed>, selected: String?, count: Int, select: (String?) -> Unit) {
    val choices = feeds.distinctBy { it.sourceId }
    ReferenceActionRow(text = { modifier ->
        Box(modifier.padding(vertical = 4.dp)) { MixedResultCount(count) }
    }, actions = {
        if (choices.size > 1) ResultSourceMenu(choices, selected, select)
        else choices.firstOrNull()?.let {
            Text(it.title, Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.labelMedium,
                color = ReadingSurfaceStyle.muted)
        }
    })
}

@Composable
internal fun ResultSourceMenu(choices: List<ResultFeed>, selected: String?, select: (String?) -> Unit) {
    if (choices.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val current = choices.firstOrNull { it.sourceId == selected }
    val label = current?.title ?: "全部来源"
    Box {
        MenuTrigger(label, expanded, { expanded = true },
            Modifier.testTag("result-source-filter").semantics { stateDescription = label })
        PageMenu(expanded, { expanded = false }) {
            PageMenuItem(text = { Text("全部来源") }, onClick = { expanded = false; select(null) },
                checked = current == null)
            choices.forEach { choice ->
                PageMenuItem(text = { Text(choice.title) }, onClick = { expanded = false; select(choice.sourceId) },
                    checked = current?.sourceId == choice.sourceId)
            }
        }
    }
}

@Composable
internal fun MixedResultCount(count: Int) {
    Text("已显示 $count 部", style = MaterialTheme.typography.labelMedium, color = ReadingSurfaceStyle.muted)
}

@Composable
internal fun ResultActionsMenu(sources: () -> Unit, help: String, sourceStatus: (() -> Unit)? = null) {
    var expanded by remember { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    Box {
        ReferenceActionsButton("结果操作", { expanded = true })
        PageMenu(expanded, { expanded = false }) {
            if (sourceStatus != null) PageMenuItem(text = { Text("来源状态") },
                onClick = { expanded = false; sourceStatus() })
            PageMenuItem(text = { Text("图源设置") }, onClick = { expanded = false; sources() })
            PageMenuItem(text = { Text("结果说明") }, onClick = { expanded = false; showHelp = true })
        }
    }
    if (showHelp) ReferenceDialog(onDismissRequest = { showHelp = false }, title = { Text("结果说明") },
        text = { Text(help, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { showHelp = false }) { Text("关闭") } })
}

@Composable
private fun MixedRequestControls(controller: AggregateSearchController, state: AggregateSearchState, feeds: List<ResultFeed>) {
    feeds.forEach { feed ->
        val result = state.results[feed.id] ?: return@forEach
        if (!result.unsupported && result.hasIssue) {
            val resume = resumeNextPage(result)
            val label = if (result.notice != null && resume) "继续加载" else "重试"
            TextButton(onClick = feedbackAttempt({ if (resume) controller.more(feed.id) else controller.refresh(feed.id) })) {
                Text("$label${resultFeedTitle(feed, feeds)}")
            }
            if (feed.sourceId == com.flux.manga.data.BaoziEndpoint.SOURCE_ID && result.error != null) BaoziBrowserHelp()
        }
    }
}

@Composable
internal fun FeedPaginationFooter(busy: Boolean, complete: Boolean, retry: (() -> Unit)? = null,
    retryLabel: String = "重试", retryModifier: Modifier = Modifier) {
    Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
        when {
            busy -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (LocalReferenceMotionEnabled.current) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Text("加载中…", style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
            }
            retry != null -> TextButton(onClick = feedbackAttempt(retry), modifier = retryModifier) { Text(retryLabel) }
            complete -> Text("已显示全部结果", style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
        }
    }
}

/** Visible-footer paging: a busy or failed source never holds up a different source. */
@Composable
internal fun MixedPagination(controller: AggregateSearchController, state: AggregateSearchState,
    scroll: androidx.compose.foundation.lazy.LazyListState,
    feeds: List<ResultFeed> = controller.sources.map { ResultFeed(it, it) }) {
    feeds.forEach { feed -> key(controller, state.query, feed.id) {
        val result = state.results[feed.id]
        AutomaticPagination(scroll, "more", result?.next, result != null && result.loaded &&
            !result.busy && !result.unsupported && result.error == null && result.appendError == null &&
            result.notice == null && result.next is SourceContinuation.Next) { controller.more(feed.id) }
    } }
    val results = feeds.mapNotNull { state.results[it.id] }
    val hasCards = results.any { it.cards.isNotEmpty() }
    val failed = feeds.filter { feed -> state.results[feed.id]?.let { it.error != null || it.appendError != null } == true }
    FeedPaginationFooter(
        busy = results.any { it.busy },
        complete = hasCards && results.size == feeds.size && results.all(::resultFeedComplete),
        retry = if (hasCards && failed.isNotEmpty()) ({
            failed.forEach { feed ->
                if (state.results[feed.id]?.appendError != null) controller.more(feed.id)
                else controller.refresh(feed.id)
            }
        }) else null,
    )
}

@Composable
internal fun MixedResultEmpty(controller: AggregateSearchController, feeds: List<ResultFeed>, state: AggregateSearchState,
    columns: Int, filtered: Boolean, clear: () -> Unit, emptyText: String) {
    val results = feeds.mapNotNull { state.results[it.id] }
    if (state.busy || state.pending(feeds)) {
        ReadLayoutPlaceholder(detail = false, columns = columns)
        return
    }
    val message = when {
        feeds.isEmpty() -> "当前没有启用可用图源，可在图源管理中开启或配置"
        results.any { it.error != null || it.appendError != null } ->
            if (results.any { it.loaded && it.error == null && it.appendError == null })
                "部分图源加载失败，其余图源暂无匹配作品"
            else "暂未获取到作品，可分别重试失败图源"
        results.any { it.notice != null } -> "本页暂无可显示作品，请查看来源提示后重试"
        results.all { it.unsupported } -> "所选来源不支持此查询"
        results.any { it.next is SourceContinuation.Next } -> "本页暂无可见作品，仍可加载后续页"
        results.any { it.unsupported } -> "部分来源不支持此查询，其他来源暂无作品"
        results.all { it.loaded } -> emptyText
        else -> "尚未读取作品"
    }
    ReferenceEmptyState(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        MixedRequestControls(controller, state, feeds)
        if (filtered) TextButton(onClick = clear) { Text("查看全部来源") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MixedSourceStatusDialog(controller: AggregateSearchController, state: AggregateSearchState,
    feeds: List<ResultFeed>, sources: () -> Unit, dismiss: () -> Unit, note: String? = null) {
    ReferenceDialog(onDismissRequest = dismiss, title = { Text("来源状态") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("按来源筛选，下拉刷新，滑到底部自动加载更多。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            note?.takeIf(String::isNotBlank)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
            }
            if (feeds.isEmpty()) Text("暂无可用来源")
            feeds.forEach { feed ->
                val result = state.results[feed.id]
                val title = resultFeedTitle(feed, feeds)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(when {
                        result == null -> "尚未请求"
                        result.busy -> "读取中 · 已加载 ${result.cards.size} 部"
                        result.unsupported -> "不支持此查询"
                        result.error != null -> "读取失败 · 保留 ${result.cards.size} 部"
                        result.appendError != null -> "部分内容失败 · 已加载 ${result.cards.size} 部"
                        result.notice != null -> "有加载提示 · 已显示 ${result.cards.size} 部"
                        resultFeedComplete(result) -> "已加载 ${result.cards.size} 部 · 已到末页"
                        result.loaded -> "已加载 ${result.cards.size} 部 · 还有后续页"
                        else -> "尚未请求"
                    }, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    (result?.error ?: result?.appendError)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (feed.sourceId == com.flux.manga.data.BaoziEndpoint.SOURCE_ID && result?.error != null) BaoziBrowserHelp()
                    result?.notice?.let { Text(it) }
                    FlowRow(itemVerticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (result?.busy == true) TextButton(onClick = { controller.cancel(feed.id) },
                            modifier = Modifier.semantics { contentDescription = "$title，取消请求" }) { Text("取消请求") }
                        else if (result != null && !result.unsupported) {
                            if (result.error != null) TextButton(onClick = feedbackAttempt({ controller.refresh(feed.id) }),
                                modifier = Modifier.semantics { contentDescription = "$title，重试读取" }) { Text("重试读取") }
                            if (result.next is SourceContinuation.Next && (result.appendError != null || result.notice != null)) {
                                val moreLabel = if (result.appendError != null) "重试未完成内容" else "继续读取"
                                TextButton(onClick = feedbackAttempt({ controller.more(feed.id) }),
                                    modifier = Modifier.semantics { contentDescription = "$title，$moreLabel" }) { Text(moreLabel) }
                            }
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("关闭") } },
        dismissButton = { TextButton(onClick = { dismiss(); sources() }) { Text("图源设置") } })
}
