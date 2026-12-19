package com.flux.manga.ui.pages

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class)
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun DetailHeading(back: () -> Unit, modifier: Modifier = Modifier, backModifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null, sourceName: String? = null) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val imeVisible = WindowInsets.isImeVisible
    val interaction = remember { MutableInteractionSource() }
    Row(modifier.fillMaxWidth().heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { if (imeVisible) { keyboard?.hide(); focus.clearFocus() } else back() },
            interactionSource = interaction,
            modifier = backModifier.size(42.dp).semantics { contentDescription = "返回" }) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                Surface(Modifier.size(36.dp), shape = CircleShape, color = ReadingSurfaceStyle.action,
                    border = BorderStroke(Dp.Hairline, ReadingSurfaceStyle.outline)) {
                    Box(contentAlignment = Alignment.Center) {
                        SettingsChevron(back = true, modifier = Modifier.size(18.dp).referencePressFeedback(interaction))
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        actions?.invoke()
    }
}

@Composable
internal fun DetailHero(
    title: String,
    cover: @Composable () -> Unit,
    titleTag: String? = null,
    sourceName: String? = null,
    updateLine: String? = null,
    highlightUpdate: Boolean = true,
    tags: @Composable () -> Unit = {},
    metadata: @Composable () -> Unit = {},
) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    if (expanded) DetailInformationDialog("完整书名", { expanded = false }) {
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val coverWidth = minOf(maxWidth * 0.33f, 112.dp)
        val coverHeight = coverWidth / ReadingSurfaceStyle.detailArtworkRatio
        val shape = RoundedCornerShape(12.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top) {
            Box(Modifier.width(coverWidth).height(coverHeight).clip(shape)
                .border(Dp.Hairline, ReadingSurfaceStyle.coverOutline, shape),
                propagateMinConstraints = true) { cover() }
            Column(Modifier.weight(1f).heightIn(min = coverHeight), verticalArrangement = Arrangement.SpaceBetween) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.then(if (titleTag != null) Modifier.testTag(titleTag) else Modifier)
                            .clickable(role = Role.Button, onClickLabel = "查看完整书名") { expanded = true }
                            .semantics { heading() })
                    ProvideTextStyle(MaterialTheme.typography.bodySmall) { metadata() }
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    sourceName?.takeIf(String::isNotBlank)?.let {
                        Surface(shape = RoundedCornerShape(7.dp), color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                            Text(it, Modifier.padding(horizontal = 8.dp, vertical = 3.dp).testTag("detail-source"),
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    updateLine?.takeIf(String::isNotBlank)?.let { BookMetadataLine(it, highlighted = highlightUpdate) }
                }
            }
        }
    }
    tags()
}

@Composable
internal fun DetailActions(
    favorite: Boolean,
    saving: Boolean,
    modifier: Modifier = Modifier,
    favoriteEnabled: Boolean = true,
    toggleFavorite: () -> Unit,
    download: (() -> Unit)?,
    read: () -> Unit,
    canRead: Boolean,
    hasProgress: Boolean,
    readModifier: Modifier = Modifier,
    favoriteModifier: Modifier = Modifier,
    description: String? = null,
    descriptionIdentity: String = "",
    readingPosition: String? = null,
    belowActions: (@Composable () -> Unit)? = null,
    tags: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().testTag("detail-actions"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < 260.dp || LocalDensity.current.fontScale >= 1.5f
            val minHeight = maxOf(44.dp, referenceActionHeight())
            @Composable fun ReadAction(modifier: Modifier) {
                ReferenceButton(onClick = read, enabled = canRead, shape = SettingsStyle.actionShape,
                    modifier = modifier.heightIn(min = minHeight).then(readModifier).semantics {
                        if (hasProgress && !readingPosition.isNullOrBlank()) stateDescription = readingPosition
                    }) {
                    ReferenceIcon(ReferenceSymbol.PLAY, Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (hasProgress) "继续阅读" else "开始阅读", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            @Composable fun SecondaryActions() {
                val actionSize = Modifier.sizeIn(minWidth = 44.dp, minHeight = minHeight)
                Surface(onClick = toggleFavorite, enabled = favoriteEnabled && !saving,
                    modifier = actionSize.then(favoriteModifier).semantics {
                        selected = favorite
                        contentDescription = if (saving) "保存收藏中" else if (favorite) "已收藏" else "收藏"
                        role = Role.Button
                    },
                    shape = SettingsStyle.actionShape,
                    border = if (favorite) null else ReadingSurfaceStyle.border,
                    color = if (favorite) colors.primaryContainer else ReadingSurfaceStyle.action,
                    contentColor = if (favorite) colors.onPrimaryContainer else colors.onSurface) {
                    Box(contentAlignment = Alignment.Center) {
                        if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else ReferenceIcon(ReferenceSymbol.BOOKMARK, filled = favorite)
                    }
                }
                if (download != null) Surface(onClick = download,
                    modifier = actionSize.semantics { contentDescription = "下载"; role = Role.Button },
                    shape = SettingsStyle.actionShape, border = ReadingSurfaceStyle.border,
                    color = ReadingSurfaceStyle.action, contentColor = colors.onSurface) {
                    Box(contentAlignment = Alignment.Center) { ReferenceIcon(ReferenceSymbol.DOWNLOAD) }
                }
            }
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    ReadAction(Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        SecondaryActions()
                    }
                }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                ReadAction(Modifier.weight(1f))
                SecondaryActions()
            }
        }
        if (hasProgress && !readingPosition.isNullOrBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(5.dp).background(colors.primary, CircleShape))
                Text("上次读到 $readingPosition", color = ReadingSurfaceStyle.muted, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        belowActions?.invoke()
        DetailDescription(description, descriptionIdentity, compact = true)
        tags?.invoke()
    }
}

@Composable
internal fun DetailDescription(description: String?, identity: String, title: String = "简介", compact: Boolean = false) {
    if (description.isNullOrBlank()) return
    var expanded by rememberSaveable(identity) { mutableStateOf(false) }
    var overflow by remember(description) { mutableStateOf(false) }
    if (expanded) DetailInformationDialog(title, { expanded = false }) { Text(description) }
    if (compact) {
        val toggle = if (overflow) Modifier.testTag("detail-description-toggle")
            .clickable(role = Role.Button, onClickLabel = "查看完整$title") { expanded = true } else Modifier
        Text(description, Modifier.fillMaxWidth().then(toggle), color = ReadingSurfaceStyle.muted,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 20.sp),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            onTextLayout = { overflow = it.hasVisualOverflow })
        return
    }
    Column(Modifier.referenceContentResize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge)
            if (overflow) TextButton(onClick = { expanded = true }, modifier = Modifier.testTag("detail-description-toggle")) {
                Text("查看完整$title")
                Spacer(Modifier.width(4.dp))
                ReferenceDisclosureChevron(false)
            }
        }
        Text(description, Modifier.clickable(enabled = overflow, onClickLabel = "查看完整$title") { expanded = true }, color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = LocalTextStyle.current,
            maxLines = 3, overflow = TextOverflow.Ellipsis,
            onTextLayout = { overflow = it.hasVisualOverflow })
    }
}

/** Chapters expand in the detail page; remote paging remains owned by the source controller. */
@Composable
internal fun DetailCatalog(entries: List<DetailCatalogEntry>, lastId: String?, open: (String) -> Unit,
    title: String = "章节目录", busy: Boolean = false, hasMore: Boolean = false, more: (() -> Unit)? = null,
    appendError: String? = null, enabled: Boolean = true,
    totalCount: Long? = null, completed: Set<String> = emptySet(), readingLabels: Map<String, String> = emptyMap(),
    recordStatus: @Composable () -> Unit = {}, chapterActions: ((DetailCatalogEntry) -> Unit)? = null,
    showSingle: Boolean = false, identity: String = title,
    chapterState: (@Composable (DetailCatalogEntry) -> Unit)? = null) {
    // A single chapter can still have an inline control supplied by the caller.
    val hideSingle = entries.size == 1 && !showSingle && chapterState == null
    if ((entries.isEmpty() || hideSingle) && !hasMore && !busy && appendError == null) return
    var reverse by rememberSaveable(identity) { mutableStateOf(false) }
    var expanded by rememberSaveable(identity) { mutableStateOf(false) }
    val sorted = remember(entries, reverse) { orderedCatalog(entries, reverse) }
    val count = totalCount ?: entries.size.toLong().takeIf { !hasMore && entries.isNotEmpty() }
    val countLabel = count?.let { "共 $it 话" } ?: "总数待确认"
    ToastEffect(appendError, NoticeTone.ERROR, busy = busy,
        actionLabel = if (more != null) "重试" else null, onAction = more)
    // An explicit expansion also drains the source's remaining pages, one request at a time.
    // A failed page stops here until the user retries; already loaded chapters stay visible.
    LaunchedEffect(identity, expanded, entries.size, hasMore, busy, appendError) {
        if (expanded && hasMore && !busy && appendError == null) more?.invoke()
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val collapsedCount = chapterGridColumns(maxWidth, LocalDensity.current.fontScale) * 6
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HorizontalDivider(thickness = Dp.Hairline, color = ReadingSurfaceStyle.outline)
            ReferenceActionRow(text = { modifier ->
                DetailCatalogHeading(title, countLabel, modifier)
            }, actions = {
                if (entries.size > 1) FilledTonalButton(onClick = { reverse = !reverse },
                    shape = ReadingSurfaceStyle.chipShape, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = ReadingSurfaceStyle.action,
                        contentColor = ReadingSurfaceStyle.accentInk)) {
                    Text(if (reverse) "倒序" else "正序", style = MaterialTheme.typography.labelMedium)
                }
            })
            DetailChapterGrid(if (expanded) sorted else sorted.take(collapsedCount), lastId, enabled,
                completed, readingLabels, chapterActions, open, sorted.size, reverse, chapterState)
            val hasHidden = !expanded && sorted.size > collapsedCount
            if (hasHidden || (hasMore && more != null)) TextButton(onClick = feedbackAttempt({
                if (!expanded) expanded = true
                // The effect starts ordinary continuation; a retained error needs an explicit retry.
                if (!busy && appendError != null) more?.invoke()
            }), enabled = !busy,
                modifier = Modifier.fillMaxWidth().testTag("detail-more-chapters")) {
                Text(when {
                    busy -> "正在加载全部章节…"
                    appendError != null -> "重试后续章节"
                    else -> "展开全部"
                })
            }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (busy && entries.isEmpty() && !hasMore) {
                    Box(Modifier.height(36.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                } else recordStatus()
            }
        }
    }
}

@Composable
private fun DetailCatalogHeading(title: String, count: String, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.alignByBaseline().semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        Text(count, Modifier.alignByBaseline(), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DetailChapterGrid(entries: List<DetailCatalogEntry>, lastId: String?, enabled: Boolean,
    completed: Set<String>, readingLabels: Map<String, String>, actions: ((DetailCatalogEntry) -> Unit)?,
    open: (String) -> Unit, size: Int, reverse: Boolean, chapterState: (@Composable (DetailCatalogEntry) -> Unit)?) {
    val rawLabels = remember(entries, size, reverse) {
        entries.mapIndexed { index, entry ->
            val ordinal = entry.ordinal ?: if (reverse) size - index else index + 1
            sourceChapterLabel(entry.title) ?: "${ordinal}话"
        }
    }
    val counts = remember(rawLabels) { rawLabels.groupingBy { it }.eachCount() }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = chapterGridColumns(maxWidth, LocalDensity.current.fontScale)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            entries.chunked(columns).forEachIndexed { rowIndex, row -> key(row.first().id) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEachIndexed { column, entry -> key(entry.id) {
                        val index = rowIndex * columns + column
                        val rawLabel = rawLabels[index]
                        val useFullTitle = counts.getValue(rawLabel) > 1
                        val label = if (useFullTitle) entry.title else rawLabel
                        val status = if (entry.id in completed) "已读" else readingLabels[entry.id] ?: entry.description
                        @Composable fun Chapter(modifier: Modifier) {
                            CatalogButton(label, entry.id == lastId, enabled, modifier,
                                entry.title, "阅读${entry.title}", status,
                                actions?.let { action -> { action(entry) } }, wrapLabel = useFullTitle) { open(entry.id) }
                        }
                        if (chapterState == null) Chapter(Modifier.weight(1f))
                        else Column(Modifier.weight(1f)) {
                            Chapter(Modifier.fillMaxWidth())
                            chapterState(entry)
                        }
                    } }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            } }
        }
    }
}

private fun chapterGridColumns(width: Dp, fontScale: Float) = when {
    width < 240.dp || fontScale >= 2f -> 1
    width < 272.dp || fontScale >= 1.3f -> 2
    else -> 3
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun CatalogButton(label: String, current: Boolean, enabled: Boolean, modifier: Modifier,
    description: String, clickLabel: String, status: String = "", longClick: (() -> Unit)? = null,
    wrapLabel: Boolean = false, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.heightIn(min = 38.dp)
        .combinedClickable(enabled = enabled, role = Role.Button, onClick = open, onClickLabel = clickLabel,
            onLongClick = longClick, onLongClickLabel = if (longClick != null) "章节信息与阅读标记" else null)
        .semantics {
            selected = current
            contentDescription = description
            stateDescription = listOfNotNull("上次阅读".takeIf { current }, status.takeIf(String::isNotBlank)).joinToString("，")
        }, contentAlignment = Alignment.Center) {
        Surface(Modifier.fillMaxWidth().heightIn(min = 38.dp), shape = RoundedCornerShape(10.dp),
            border = if (!ReadingSurfaceStyle.dark && !current) ReadingSurfaceStyle.border else null,
            color = when {
                current -> colors.primary
                status == "已读" -> ReadingSurfaceStyle.action.copy(alpha = 0.65f)
                else -> ReadingSurfaceStyle.action
            },
            contentColor = when {
                current -> colors.onPrimary
                status == "已读" -> ReadingSurfaceStyle.muted
                else -> colors.onSurface
            }) {
            Box(Modifier.padding(horizontal = 5.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = if (wrapLabel) Int.MAX_VALUE else 1, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
