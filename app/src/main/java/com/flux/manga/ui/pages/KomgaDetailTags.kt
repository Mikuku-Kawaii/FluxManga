package com.flux.manga.ui.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun KomgaDetailTags(sourceId: String, mangaId: String, tags: List<String>?, compact: Boolean = false, open: (String, String) -> Unit) {
    key(sourceId, mangaId) {
        WorkTags(tags?.map { it to it }, compact = compact) { id, _ -> open(sourceId, id) }
    }
}

/** Source identities and click actions stay attached to each visible tag. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WorkTags(tags: List<Pair<String, String>>?, canOpen: (String) -> Boolean = { true }, compact: Boolean = false,
    openInDialog: Boolean = false, maxRows: Int = 2, open: (String, String) -> Unit) {
    if (tags.isNullOrEmpty()) return
    var expanded by rememberSaveable(tags) { mutableStateOf(false) }
    val dialog = openInDialog || tags.size > 60
    val full = LocalDetailFullInformation.current
    val dismissInformation = LocalDetailInformationDismiss.current
    val gap = if (compact) 4.dp else 8.dp
    @Composable fun Tag(name: String, id: String) {
        DetailTagButton(name, onClick = if (canOpen(id)) ({
            if (dialog) expanded = false
            dismissInformation?.invoke()
            open(id, name)
        }) else null)
    }
    @Composable fun Toggle() {
        DetailTagButton(if (expanded && !dialog) "收起" else "展开全部 ${tags.size} 个",
            onClick = { expanded = !expanded }, modifier = Modifier.testTag("detail-tags-expand"), accent = true)
    }
    val modifier = Modifier.fillMaxWidth().testTag("detail-tags")
    if (full || (expanded && !dialog)) {
        FlowRow(if (full) modifier else modifier.referenceToolEntrance(fromTop = true),
            horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.forEach { (name, id) -> Tag(name, id) }
            if (!full) Toggle()
        }
        return
    }
    // Stop at the first chip outside the preview. Only an overflowing list needs a toggle.
    SubcomposeLayout(modifier) { constraints ->
        val child = constraints.copy(minWidth = 0, minHeight = 0)
        val spacing = gap.roundToPx()
        val rowGap = 8.dp.roundToPx()
        val rows = mutableListOf(mutableListOf<Placeable>())
        var width = 0
        for ((index, tag) in tags.withIndex()) {
            val chip = subcompose(index) { Tag(tag.first, tag.second) }.single().measure(child)
            if (width > 0 && width + spacing + chip.width > constraints.maxWidth) {
                if (rows.size >= maxRows) {
                    val toggle = subcompose("toggle") { Toggle() }.single().measure(child)
                    val last = rows.last()
                    while (last.isNotEmpty() && width + spacing + toggle.width > constraints.maxWidth) {
                        width -= last.removeAt(last.lastIndex).width + spacing
                    }
                    last.add(toggle)
                    break
                }
                rows.add(mutableListOf())
                width = 0
            }
            if (width > 0) width += spacing
            rows.last().add(chip)
            width += chip.width
        }
        val heights = rows.map { row -> row.maxOf { it.height } }
        val height = heights.sum() + (rows.size - 1) * rowGap
        layout(constraints.maxWidth, constraints.constrainHeight(height)) {
            var y = 0
            rows.forEachIndexed { index, row ->
                var x = 0
                row.forEach { chip ->
                    chip.placeRelative(x, y + (heights[index] - chip.height) / 2)
                    x += chip.width + spacing
                }
                y += heights[index] + rowGap
            }
        }
    }
    if (dialog && expanded) ReferenceDialog(onDismissRequest = { expanded = false }, title = { Text("作品标签") },
        text = {
            FlowRow(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tags.forEach { (name, id) -> Tag(name, id) }
            }
        }, confirmButton = { TextButton({ expanded = false }) { Text("关闭") } })
}

@Composable
private fun DetailTagButton(label: String, onClick: (() -> Unit)?, modifier: Modifier = Modifier, accent: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(10.dp),
        border = if (accent) null else ReadingSurfaceStyle.border,
        color = if (accent) colors.primaryContainer else ReadingSurfaceStyle.action,
        contentColor = if (accent) colors.onPrimaryContainer else colors.onSurfaceVariant) {
        val interaction = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
        Box(modifier.then(interaction).heightIn(min = 34.dp).padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium))
        }
    }
}
