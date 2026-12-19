package com.flux.manga.ui.pages

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import com.flux.manga.core.SourceContinuation

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SourceBrowseHeading(title: String, back: () -> Unit,
    browseLabel: String, browse: () -> Unit, sources: () -> Unit, help: String, backTag: String = "source-browse-back") {
    var menu by remember { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val imeVisible = WindowInsets.isImeVisible
    SettingsHeading(title, "", { if (imeVisible) { keyboard?.hide(); focus.clearFocus() } else back() },
        backModifier = Modifier.testTag(backTag), actions = {
            Box {
                ReferenceActionsButton("浏览操作", { menu = true })
                PageMenu(menu, { menu = false }) {
                    PageMenuItem(text = { Text(browseLabel) }, onClick = { menu = false; keyboard?.hide(); focus.clearFocus(); browse() })
                    PageMenuItem(text = { Text("图源设置") }, onClick = { menu = false; sources() })
                    PageMenuItem(text = { Text("浏览说明") }, onClick = { menu = false; showHelp = true })
                }
            }
        })
    if (showHelp) ReferenceDialog(onDismissRequest = { showHelp = false }, title = { Text("浏览说明") },
        text = { Text(help, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { showHelp = false }) { Text("关闭") } })
}

@Composable
internal fun SourceBrowseQuery(query: String, change: (String) -> Unit, enabled: Boolean, submit: () -> Unit, tag: String) {
    ReferenceSubmitSearchField(query, { change(it.take(200)) }, "搜索作品", submit,
        modifier = Modifier.fillMaxWidth().testTag(tag), submitEnabled = enabled)
}

@Composable
internal fun SourceBrowseStatus(state: DiscoveryFeedState, refresh: () -> Unit, cancel: () -> Unit,
    emptyText: String, columns: Int = 3) {
    if (state.cards.isNotEmpty()) {
        if (state.unsupported) ToastEffect("此来源不支持当前查询", NoticeTone.INFO, busy = state.busy)
        else ToastEffect(state.error ?: state.notice, if (state.error != null) NoticeTone.ERROR else NoticeTone.INFO,
            busy = state.busy, actionLabel = "重试", onAction = refresh)
        return
    }
    when {
        state.busy -> Column(Modifier.semantics {
            customActions = listOf(CustomAccessibilityAction("取消请求") { cancel(); true })
        }) {
            ReadLayoutPlaceholder(detail = false, columns = columns)
            TextButton(onClick = cancel) { Text("取消请求") }
        }
        state.unsupported -> Text("此来源不支持当前查询")
        state.error != null -> ReadFailure(state.error, refresh)
        state.appendError != null -> ReadFailure(state.appendError, refresh)
        state.notice != null -> ReferenceEmptyState(state.notice) {
            TextButton(onClick = feedbackAttempt(refresh)) { Text("重新读取") }
        }
        state.loaded -> ReferenceEmptyState(
            if (state.next is SourceContinuation.Next) "本页暂无作品，仍可加载后续页" else emptyText)
    }
}

@Composable
internal fun SourceBrowsePagination(state: DiscoveryFeedState, more: () -> Unit, tag: String,
    scroll: androidx.compose.foundation.lazy.LazyListState, footerKey: String = "pagination", refresh: (() -> Unit)? = null) {
    AutomaticPagination(scroll, footerKey, state.next,
        state.loaded && !state.busy && !state.unsupported && state.error == null &&
            state.appendError == null && state.notice == null && state.next is SourceContinuation.Next, more)
    val canResume = state.next is SourceContinuation.Next && !state.unsupported && state.error == null &&
        (state.appendError != null || state.notice != null)
    if (state.appendError != null && state.cards.isNotEmpty()) {
        ToastEffect(state.appendError, NoticeTone.ERROR, busy = state.busy,
            actionLabel = if (canResume) "重试" else null, onAction = more)
    }
    FeedPaginationFooter(
        busy = state.busy,
        complete = resultFeedComplete(state) && state.cards.isNotEmpty(),
        retry = when {
            canResume -> more
            state.error != null && state.cards.isNotEmpty() -> refresh
            else -> null
        },
        retryLabel = when {
            state.appendError != null -> "重试后续页"
            state.notice != null -> "继续读取"
            else -> "重试"
        },
        retryModifier = Modifier.testTag(tag),
    )
}
