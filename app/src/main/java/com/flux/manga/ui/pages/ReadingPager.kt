package com.flux.manga.ui.pages

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.flux.manga.data.ReadingMode
import com.flux.manga.data.ContentPriority
import com.flux.manga.data.ContentPriorityContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Page images are warmed independently of offscreen Compose content. */
@Composable
internal fun ReadingPager(state: PagerState, mode: ReadingMode, tag: String, pageKey: (Int) -> Any,
    enabled: Boolean = true, content: @Composable PagerScope.(Int) -> Unit) {
    if (mode == ReadingMode.VERTICAL) VerticalPager(state, beyondViewportPageCount = 0, userScrollEnabled = enabled,
        modifier = Modifier.fillMaxSize().testTag(tag), key = pageKey, pageContent = content)
    else HorizontalPager(state, reverseLayout = mode == ReadingMode.RTL, beyondViewportPageCount = 0, userScrollEnabled = enabled,
        modifier = Modifier.fillMaxSize().testTag(tag), key = pageKey, pageContent = content)
}

@Composable
internal fun PagerState.isReaderPageVisible(group: Int): Boolean = remember(this, group) {
    derivedStateOf { group == currentPage || layoutInfo.visiblePagesInfo.any { it.index == group } }
}.value

@Composable
internal fun <P : Any> PreloadPagerNeighbors(
    pager: PagerState, pages: List<P>, width: Int, spread: Boolean, activeEpoch: Long?,
    pageKey: (P) -> Any, allowed: IntRange? = null, failed: (Exception) -> Unit = {},
    warm: suspend (Int, P, Int) -> Unit,
) {
    if (activeEpoch == null || width <= 0 || pages.isEmpty()) return
    val unit = if (spread) 2 else 1
    val last = pages.lastIndex / unit
    val settled = pager.settledPage
    val target = pager.targetPage
    if (settled > last && target > last) return
    var previous by remember(pager) { mutableIntStateOf(settled) }
    var lastDirection by remember(pager) { mutableIntStateOf(1) }
    val direction = when {
        target != settled -> target.compareTo(settled)
        settled != previous -> settled.compareTo(previous)
        else -> lastDirection
    }
    SideEffect {
        if (settled != previous) {
            lastDirection = settled.compareTo(previous)
            previous = settled
        }
    }
    val focus = target.coerceIn(0, last)
    val indices = listOf(focus, focus + direction, focus + 2 * direction, focus - direction, settled)
        .distinct().filter { it in 0..last }.flatMap { spreadIndices(it, pages.size, spread, rtl = false) }
    val gate = remember(pager) { Semaphore(1) }
    val load by rememberUpdatedState(warm)
    val onFailure by rememberUpdatedState(failed)
    for (index in indices) {
        if (allowed != null && index !in allowed) continue
        val page = pages[index]
        val pageWidth = pagedImageWidth(width, index, pages.size, spread)
        key(pageKey(page), pageWidth) {
            val neighbor by rememberUpdatedState(index / unit != settled)
            LaunchedEffect(pager, activeEpoch) {
                // The foreground owns the initial screen. Keep an already running neighbor
                // alive when it becomes visible so the image loader can promote and join it.
                snapshotFlow { neighbor }.first { it }
                gate.withPermit {
                    if (!neighbor) return@withPermit
                    try { withContext(ContentPriorityContext(ContentPriority.NEIGHBOR)) { load(index, page, pageWidth) } }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { onFailure(failure) }
                }
            }
        }
    }
}
