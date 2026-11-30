package com.flux.manga.ui.pages

import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlin.math.abs

internal fun displayedTileHeight(width: Int, sourceWidth: Int, rows: Int) =
    (rows.toLong() * width / sourceWidth.coerceAtLeast(1)).coerceIn(1, Int.MAX_VALUE.toLong()).toInt()

private data class StripView<T>(val tiles: List<T>, val first: Int, val last: Int, val height: Int,
    val scrolling: Boolean, val pageRange: IntRange?)
private data class StripTarget<T>(val tile: T, val previewOnly: Boolean = false)

/** Keep intersecting work alive when LazyColumn publishes a new visible range. */
@Composable
internal fun <T : Any> PreloadStripWindow(
    list: LazyListState, tiles: List<T>, width: Int, enabled: Boolean, pageRange: IntRange? = null,
    keyOf: (T) -> String, pageIndex: (T) -> Int, heightOf: (T) -> Int?,
    buffered: (T) -> Unit = {}, failed: (Exception) -> Unit = {}, warm: suspend (T, Boolean) -> Unit,
) {
    val latestTiles by rememberUpdatedState(tiles)
    val latestRange by rememberUpdatedState(pageRange)
    val load by rememberUpdatedState(warm)
    val ready by rememberUpdatedState(buffered)
    val onFailure by rememberUpdatedState(failed)
    LaunchedEffect(list, width, enabled) {
        if (!enabled || width <= 0) return@LaunchedEffect
        val changed = Channel<Unit>(Channel.CONFLATED)
        var targets = emptyList<StripTarget<T>>()
        var firstScreen = emptyList<StripTarget<T>>()
        var anchor: T? = null
        val attempted = mutableSetOf<StripTarget<T>>()
        val completed = mutableSetOf<StripTarget<T>>()
        var running: StripTarget<T>? = null
        var work: Job? = null

        launch {
            for (signal in changed) {
                while (isActive) {
                    if (firstScreen.all { it in completed && heightOf(it.tile) != null }) anchor?.let(ready)
                    val next = targets.firstOrNull { it !in attempted } ?: break
                    attempted.add(next)
                    running = next
                    work = launch {
                        try {
                            load(next.tile, next.previewOnly)
                            if (next in targets) completed.add(next)
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (error: Exception) { onFailure(error) }
                    }
                    work?.join()
                    running = null
                }
            }
        }

        var previousKey: String? = null
        var previousFirst = 0
        var lastMove = 0L
        var direction = 1
        var fast = false
        snapshotFlow {
            val all = latestTiles
            val info = list.layoutInfo
            fun index(item: LazyListItemInfo): Int {
                if (item.key == "next-status" || item.key == "series-end") return -1
                if (all.getOrNull(item.index)?.let(keyOf) == item.key) return item.index
                return all.indexOfFirst { keyOf(it) == item.key }
            }
            val visible = info.visibleItemsInfo
            StripView(all, visible.firstNotNullOfOrNull { index(it).takeIf { n -> n >= 0 } } ?: -1,
                visible.asReversed().firstNotNullOfOrNull { index(it).takeIf { n -> n >= 0 } } ?: -1,
                info.viewportSize.height, list.isScrollInProgress, latestRange)
        }.collect { view ->
            anchor = view.tiles.getOrNull(view.first)
            val key = anchor?.let(keyOf)
            if (key != previousKey && key != null) {
                val now = SystemClock.uptimeMillis()
                if (previousKey != null && view.first != previousFirst) {
                    direction = if (view.first > previousFirst) 1 else -1
                    fast = abs(view.first - previousFirst) > 1 || now - lastMove < 180L
                }
                previousKey = key
                lastMove = now
            }
            previousFirst = view.first
            if (!view.scrolling) fast = false

            fun side(step: Int, screens: Int): List<T> = buildList {
                if (view.first < 0 || view.last < view.first || view.height <= 0) return@buildList
                var remaining = view.height.toLong() * screens
                var index = if (step > 0) view.last + 1 else view.first - 1
                while (remaining > 0 && index in view.tiles.indices) {
                    val tile = view.tiles[index]
                    if (view.pageRange?.contains(pageIndex(tile)) == false) break
                    add(tile)
                    remaining -= heightOf(tile) ?: view.height
                    index += step
                }
            }
            firstScreen = side(direction, 1).map { StripTarget(it) }
            val ahead = side(direction, 3)
            targets = buildList {
                addAll(firstScreen)
                if (fast) side(direction, 5).drop(firstScreen.size).forEach { add(StripTarget(it, true)) }
                ahead.drop(firstScreen.size).forEach { add(StripTarget(it)) }
                side(-direction, 1).forEach { add(StripTarget(it)) }
            }
            attempted.retainAll(targets.toSet())
            completed.retainAll(attempted)
            running?.let { active ->
                // A tile entering the viewport is handed to its visible consumer.
                val visible = (view.first..view.last).any { view.tiles.getOrNull(it)?.let(keyOf) == keyOf(active.tile) }
                if (!visible && active !in targets) work?.cancel()
            }
            changed.trySend(Unit)
        }
    }
}
