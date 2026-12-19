package com.flux.manga.ui.pages

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/** Compose alongside the list so retry feedback is independent of item spacing and recycling. */
@Composable
internal fun ReadRefreshErrorToast(hasContent: Boolean, busy: Boolean, error: String?, refresh: () -> Unit) {
    if (hasContent && !busy && !error.isNullOrBlank()) {
        ToastEffect("刷新失败，已保留上次内容：$error", NoticeTone.ERROR, busy = false,
            actionLabel = "重试", onAction = refresh)
    }
}

/** Read failures change presentation only; the caller keeps its cached data and form inputs. */
internal fun LazyListScope.readContentLayout(hasContent: Boolean, busy: Boolean, error: String?,
    refresh: () -> Unit, detail: Boolean = false, cancel: (() -> Unit)? = null): Boolean {
    if (!busy && error != null && !hasContent) {
        item("read-failure") { ReadFailure(error, refresh) }
        return false
    }
    if (!hasContent) {
        item("read-layout") {
            Column {
                ReadLayoutPlaceholder(detail)
                if (busy && cancel != null) TextButton(onClick = cancel) { Text("取消请求") }
            }
        }
        return false
    }
    return true
}

@Composable
internal fun ReadFailure(reason: String, refresh: () -> Unit) {
    Column(Modifier.fillMaxWidth().heightIn(min = 220.dp).padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ReferenceIcon(ReferenceSymbol.UPDATE, Modifier.size(30.dp))
        Text("加载失败", style = MaterialTheme.typography.titleLarge)
        Text(reason, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        ReferenceButton(onClick = feedbackAttempt(refresh)) { Text("刷新") }
    }
}

/** The same cover/title/actions/grid geometry is present before the first response. */
@Composable
internal fun ReadLayoutPlaceholder(detail: Boolean = false, columns: Int = 3) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "正在加载内容" },
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (detail) {
            DetailLayoutPlaceholder()
        } else {
            repeat(2) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(columns) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ReadingSurfaceStyle.stackedBookTitleGap)) {
                            ReadPlaceholder(Modifier.fillMaxWidth().aspectRatio(ReadingSurfaceStyle.bookCoverRatio),
                                ReadingSurfaceStyle.coverShape)
                            ReadPlaceholder(Modifier.fillMaxWidth().height(14.dp))
                            ReadPlaceholder(Modifier.fillMaxWidth(.6f).height(11.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailLayoutPlaceholder() {
    val coverWidth = 112.dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ReadingSurfaceStyle.sideBookTitleGap)) {
        ReadPlaceholder(Modifier.width(coverWidth).aspectRatio(ReadingSurfaceStyle.detailArtworkRatio), RoundedCornerShape(12.dp))
        Column(Modifier.weight(1f).height(coverWidth / ReadingSurfaceStyle.detailArtworkRatio),
            verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ReadPlaceholder(Modifier.fillMaxWidth().height(24.dp))
                ReadPlaceholder(Modifier.fillMaxWidth(.62f).height(14.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ReadPlaceholder(Modifier.width(68.dp).height(22.dp), ReadingSurfaceStyle.capsuleShape)
                ReadPlaceholder(Modifier.fillMaxWidth(.8f).height(12.dp))
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ReadPlaceholder(Modifier.weight(1f).height(44.dp), ReadingSurfaceStyle.actionButtonShape)
        repeat(2) { ReadPlaceholder(Modifier.size(44.dp), ReadingSurfaceStyle.actionButtonShape) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ReadPlaceholder(Modifier.fillMaxWidth().height(14.dp))
        ReadPlaceholder(Modifier.fillMaxWidth(.72f).height(14.dp))
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(2) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { ReadPlaceholder(Modifier.weight(1f).height(38.dp), ReadingSurfaceStyle.chipShape) }
            }
        }
    }
}

@Composable
internal fun ReadPlaceholder(modifier: Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    val pulse = if (LocalReferenceMotionEnabled.current) {
        val opacity = rememberInfiniteTransition(label = "read-placeholder").animateFloat(
            initialValue = .55f, targetValue = .95f,
            animationSpec = infiniteRepeatable(tween(950), RepeatMode.Reverse),
            label = "placeholder-alpha",
        )
        Modifier.graphicsLayer { alpha = opacity.value }
    } else Modifier
    Spacer(modifier.then(pulse).background(ReadingSurfaceStyle.placeholderSurface, shape))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReadTagPlaceholder(columns: Int = 2) {
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "正在加载标签" }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(2) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(columns) { ReadPlaceholder(Modifier.weight(1f).height(54.dp), ReadingSurfaceStyle.actionButtonShape) }
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(72, 88, 64, 96, 80, 68, 92, 76, 84, 64, 88, 72).forEach { width ->
                ReadPlaceholder(Modifier.width(width.dp).height(40.dp), RoundedCornerShape(20.dp))
            }
        }
    }
}
