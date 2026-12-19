package com.flux.manga.ui.pages

import com.flux.manga.R
import com.flux.manga.ui.LucideIcon
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
internal fun ShelfSelectionBar(
    canEdit: Boolean, hasBooks: Boolean, count: Int, processing: Boolean,
    selectAll: () -> Unit, clear: () -> Unit, organize: () -> Unit, unfavorite: () -> Unit, cancel: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("已选 $count 部", Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleMedium)
        ShelfTextButton("全选", selectAll, enabled = canEdit && hasBooks)
        ShelfTextButton("清空", clear, enabled = canEdit && count > 0)
        ShelfTextButton(if (processing) "停止" else "取消", cancel, enabled = true)
    }
    if (!processing) Row(Modifier.fillMaxWidth().padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val enabled = canEdit && count > 0
        FilledTonalButton(organize, Modifier.weight(1f).heightIn(min = 48.dp), enabled = enabled,
            shape = SettingsStyle.actionShape, contentPadding = PaddingValues(horizontal = 8.dp),
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) { Text("分组整理") }
        OutlinedButton(unfavorite, Modifier.weight(1f).heightIn(min = 48.dp), enabled = enabled,
            shape = SettingsStyle.actionShape, contentPadding = PaddingValues(horizontal = 8.dp),
            border = ReadingSurfaceStyle.border,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("取消收藏") }
    }
}

@Composable
internal fun ShelfTextButton(label: String, action: () -> Unit, enabled: Boolean,
    modifier: Modifier = Modifier, selected: Boolean? = null, drawSelection: Boolean = true) {
    val background = referenceStateColor(if (selected == true && drawSelection) MaterialTheme.colorScheme.onSurface else Color.Transparent)
    val ink = referenceStateColor(if (selected == true) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface)
    TextButton(action, enabled = enabled, shape = ReadingSurfaceStyle.capsuleShape,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        colors = ButtonDefaults.textButtonColors(containerColor = background,
            contentColor = ink),
        modifier = modifier.then(if (selected != null) Modifier.semantics { this.selected = selected } else Modifier)) {
        Text(label)
    }
}

internal val shelfFilterOrder = listOf(ShelfFilter.ALL, ShelfFilter.UNREAD, ShelfFilter.READING, ShelfFilter.READ)

/** The equal-width segments and their indicator share the trough's padded bounds. */
@Composable
internal fun ShelfFilterIndicator(filter: ShelfFilter, modifier: Modifier = Modifier) {
    val enabled = LocalReferenceMotionEnabled.current
    val spec = if (enabled) tween<Float>(220, easing = LinearOutSlowInEasing) else snap<Float>()
    val position by animateFloatAsState(shelfFilterOrder.indexOf(filter).toFloat(), spec, label = "filter-position")
    val color = ReadingSurfaceStyle.card
    val outline = ReadingSurfaceStyle.outline
    Canvas(modifier.clearAndSetSemantics { }) {
        val width = size.width / shelfFilterOrder.size
        val left = if (layoutDirection == LayoutDirection.Rtl) size.width - (position + 1f) * width else position * width
        val origin = Offset(left, 0f)
        val segment = Size(width, size.height)
        val radius = CornerRadius(10.dp.toPx())
        drawRoundRect(color, origin, segment, radius)
        drawRoundRect(outline, origin, segment, radius, style = Stroke(width = Stroke.HairlineWidth))
    }
}

/** Results slide in the filter's navigation direction without fading or changing layout. */
@Composable
internal fun shelfResultSlide(filter: ShelfFilter): Modifier {
    val enabled = LocalReferenceMotionEnabled.current
    val offset = remember { Animatable(0f) }
    var previous by remember { mutableStateOf(filter) }
    LaunchedEffect(filter, enabled) {
        val changed = previous != filter
        val direction = if (shelfFilterOrder.indexOf(filter) > shelfFilterOrder.indexOf(previous)) 1f else -1f
        previous = filter
        if (enabled && changed) {
            // Rapid selections continue from the current drawn position rather than jumping again.
            if (offset.value == 0f) offset.snapTo(direction)
            offset.animateTo(0f, tween(220, easing = LinearOutSlowInEasing))
        } else offset.snapTo(0f)
    }
    return Modifier.graphicsLayer {
        translationX = if (enabled) offset.value * 64.dp.toPx() else 0f
    }
}

/** The tile owns the touch target and checkbox semantics; this badge is decorative. */
@Composable
internal fun ShelfSelectionBadge(checked: Boolean, modifier: Modifier = Modifier) {
    Surface(modifier.size(26.dp).clearAndSetSemantics { }, shape = CircleShape,
        color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        border = BorderStroke(1.dp, if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)) {
        if (checked) {
            LucideIcon(R.drawable.lucide_check, Modifier.padding(6.dp))
        }
    }
}
