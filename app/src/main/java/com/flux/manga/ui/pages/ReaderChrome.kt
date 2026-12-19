package com.flux.manga.ui.pages

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.flux.manga.R
import com.flux.manga.data.ReadingMode
import com.flux.manga.ui.LucideIcon
import kotlin.math.roundToInt

private val ReaderBarSurface = Color(0xEB13161E)
private val ReaderBarInk = Color(0xFFF2F4F8)
private val ReaderBarMuted = Color(0xFF96A0B2)
private val ReaderBarOutline = Color.White.copy(alpha = .10f)
private val ReaderBarAccent: Color
    @Composable get() = if (ReadingSurfaceStyle.dark) MaterialTheme.colorScheme.primary else Color(0xFF5D9CFF)

internal val LocalReaderTap = staticCompositionLocalOf<(() -> Unit)?> { null }
internal val LocalReaderChromeVisible = staticCompositionLocalOf { true }

@Composable
internal fun ReaderImmersive(showChrome: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(showChrome)
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    fun apply() {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (latest) controller.show(WindowInsetsCompat.Type.systemBars()) else controller.hide(WindowInsetsCompat.Type.systemBars())
    }
    DisposableEffect(window, owner) {
        val oldBehavior = controller.systemBarsBehavior
        val before = ViewCompat.getRootWindowInsets(window.decorView)
        val statusVisible = before?.isVisible(WindowInsetsCompat.Type.statusBars()) ?: true
        val navigationVisible = before?.isVisible(WindowInsetsCompat.Type.navigationBars()) ?: true
        fun restore() {
            controller.systemBarsBehavior = oldBehavior
            if (statusVisible) controller.show(WindowInsetsCompat.Type.statusBars()) else controller.hide(WindowInsetsCompat.Type.statusBars())
            if (navigationVisible) controller.show(WindowInsetsCompat.Type.navigationBars()) else controller.hide(WindowInsetsCompat.Type.navigationBars())
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) apply()
            if (event == Lifecycle.Event.ON_PAUSE) restore()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); restore() }
    }
    LaunchedEffect(window, owner, showChrome) {
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) apply()
    }
}

@Composable
internal fun ReaderCanvas(modifier: Modifier = Modifier, content: @Composable BoxWithConstraintsScope.() -> Unit) {
    val tap by rememberUpdatedState(LocalReaderTap.current)
    BoxWithConstraints(modifier.pointerInput(Unit) { detectTapGestures(onTap = { tap?.invoke() }) }, content = content)
}

@Composable
internal fun ReaderTopBar(title: String, mode: ReadingMode, enabled: Boolean, leaving: Boolean,
    back: () -> Unit, local: Boolean = false, bookmarks: (() -> Unit)? = null, chapters: (() -> Unit)? = null,
    chapter: String? = null) {
    var fullTitle by remember { mutableStateOf(false) }
    if (fullTitle) ReferenceDialog(onDismissRequest = { fullTitle = false }, title = { Text("当前阅读") },
        text = { Text(listOfNotNull(title, chapter).joinToString("\n"), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton({ fullTitle = false }) { Text("关闭") } })
    ReaderBar(top = true) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            val iconColors = IconButtonDefaults.iconButtonColors(contentColor = ReaderBarInk,
                disabledContentColor = ReaderBarMuted.copy(alpha = .4f))
            IconButton(back, enabled = !leaving, colors = iconColors,
                modifier = Modifier.testTag(if (local) "reader-back" else "online-reader-back")
                    .semantics { contentDescription = "返回" }) { ReferenceIcon(ReferenceSymbol.PREVIOUS, Modifier.size(24.dp)) }
            Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "查看完整标题") { fullTitle = true }
                .padding(vertical = 4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(chapter ?: mode.label, style = MaterialTheme.typography.labelSmall, color = ReaderBarMuted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (chapters != null) TextButton(chapters, enabled = enabled, contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = ReaderBarInk,
                    disabledContentColor = ReaderBarMuted.copy(alpha = .4f))) {
                ReferenceIcon(ReferenceSymbol.BOOK, Modifier.size(17.dp))
                Spacer(Modifier.width(5.dp))
                Text("目录")
            }
            if (bookmarks != null) IconButton(bookmarks, enabled = enabled, colors = iconColors,
                modifier = Modifier.testTag("reader-bookmarks").semantics { contentDescription = "书签与备注" }) {
                ReferenceIcon(ReferenceSymbol.BOOKMARK)
            }
        }
    }
}

@Composable
private fun ReaderBar(top: Boolean, content: @Composable () -> Unit) {
    val sides = if (top) WindowInsetsSides.Top else WindowInsetsSides.Bottom
    Surface(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(sides + WindowInsetsSides.Horizontal))
        .padding(start = 10.dp, end = 10.dp, top = if (top) 8.dp else 0.dp, bottom = if (top) 0.dp else 8.dp),
        shape = RoundedCornerShape(18.dp), color = ReaderBarSurface, contentColor = ReaderBarInk,
        border = BorderStroke(Dp.Hairline, ReaderBarOutline), shadowElevation = 4.dp, content = content)
}

@Composable
internal fun ReaderStatusPill(modifier: Modifier = Modifier, shape: RoundedCornerShape = RoundedCornerShape(14.dp),
    content: @Composable ColumnScope.() -> Unit) {
    // Shared loading and retry controls also need readable colors in Daylight.
    MaterialTheme(colorScheme = darkColorScheme(primary = ReaderBarAccent, onSurface = ReaderBarInk, onSurfaceVariant = ReaderBarMuted)) {
        Surface(modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 10.dp), shape = shape, color = ReaderBarSurface, contentColor = ReaderBarInk,
            border = BorderStroke(Dp.Hairline, ReaderBarOutline)) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, content = content)
        }
    }
}

@Composable
internal fun Modifier.readerBottomClearance(chrome: Boolean): Modifier =
    windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
        .padding(bottom = if (chrome) 128.dp else 16.dp)

/** A sibling of the seek bar so feedback never participates in its measurement. */
@Composable
internal fun BoxScope.ReaderBottomNotices(chrome: Boolean, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.align(Alignment.BottomCenter).readerBottomClearance(chrome).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally,
        content = content)
}

/** Preview while dragging. A release issues a single position command. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSeekBar(identity: Any, page: Int, total: Int, enabled: Boolean, jump: (Int) -> Unit,
    previous: () -> Unit, next: () -> Unit, canPrevious: Boolean, canNext: Boolean,
    showPage: () -> Unit, showTool: (ReaderTool) -> Unit, hide: () -> Unit, local: Boolean = false) {
    var preview by remember(identity, total) { mutableStateOf<Float?>(null) }
    var menu by remember { mutableStateOf(false) }
    val last = (total - 1).coerceAtLeast(0)
    val current = (preview ?: page.toFloat()).coerceIn(0f, last.toFloat())
    val pageStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
    val slotDigits = total.coerceAtLeast(1).toString().length.coerceAtLeast(2)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val slotWidth = remember(measurer, density, pageStyle, slotDigits) {
        val pixels = measurer.measure("8".repeat(slotDigits), style = pageStyle, maxLines = 1).size.width
        with(density) { pixels.toDp() } + 10.dp
    }
    val pageSlot = Modifier.widthIn(min = slotWidth).heightIn(min = 36.dp).clip(RoundedCornerShape(8.dp))
        .clickable(enabled = enabled, role = Role.Button, onClick = showPage)
    val tint = ReaderBarAccent.copy(alpha = if (enabled && total > 1) 1f else .4f)
    ReaderBar(top = false) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(pageSlot.testTag(if (local) "reader-position" else "online-reader-position")
                    .semantics { contentDescription = "第 ${current.roundToInt() + 1} 页，共 $total 页，点击跳转页码" },
                    contentAlignment = Alignment.Center) {
                    Text("${current.roundToInt() + 1}", style = pageStyle, color = ReaderBarInk, maxLines = 1, softWrap = false)
                }
                Slider(current, { preview = it }, Modifier.weight(1f)
                    .testTag(if (local) "reader-page-slider" else "online-reader-page-slider")
                    .semantics { contentDescription = "拖动跳转页码" }, enabled = enabled && total > 1,
                    valueRange = 0f..last.coerceAtLeast(1).toFloat(),
                    thumb = {
                        Box(Modifier.size(18.dp).background(ReaderBarSurface, CircleShape)
                            .padding(2.dp).background(tint, CircleShape))
                    },
                    track = { slider ->
                        val fraction = (slider.value / last.coerceAtLeast(1)).coerceIn(0f, 1f)
                        Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = .20f), CircleShape)) {
                            Spacer(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(tint, CircleShape))
                        }
                    },
                    onValueChangeFinished = {
                        preview?.let { if (enabled) jump(it.roundToInt().coerceIn(0, last)) }
                        preview = null
                    })
                Box(pageSlot.semantics { contentDescription = "共 $total 页，点击跳转页码" },
                    contentAlignment = Alignment.Center) {
                    Text("$total", style = pageStyle, color = ReaderBarMuted, maxLines = 1, softWrap = false)
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val tight = maxWidth < 280.dp || density.fontScale >= 1.3f
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    ReaderDockAction("上一页", previous, Modifier.weight(1f).testTag(if (local) "reader-prev" else "online-reader-prev"),
                        enabled = enabled && canPrevious) { ReferenceIcon(ReferenceSymbol.PREVIOUS, Modifier.size(17.dp)) }
                    ReaderDockAction("阅读方式", { showTool(ReaderTool.MODE) }, Modifier.weight(1f),
                        enabled = enabled, label = if (tight) null else "方式") {
                        LucideIcon(R.drawable.lucide_arrow_right_left, Modifier.size(17.dp))
                    }
                    ReaderDockAction("阅读选项", { showTool(ReaderTool.OPTIONS) }, Modifier.weight(1f),
                        enabled = enabled, label = if (tight) null else "选项") {
                        LucideIcon(R.drawable.lucide_list, Modifier.size(17.dp))
                    }
                    Box(Modifier.weight(1f)) {
                        ReaderDockAction("阅读工具", { menu = true },
                            Modifier.fillMaxWidth().testTag(if (local) "reader-tools" else "online-reader-tools"),
                            label = if (tight) null else "工具") {
                            ReferenceIcon(ReferenceSymbol.OPTIONS, Modifier.size(17.dp))
                        }
                        PageMenu(menu, { menu = false }) {
                            PageMenuItem(text = { Text("阅读方式") }, enabled = enabled, onClick = { menu = false; showTool(ReaderTool.MODE) })
                            PageMenuItem(text = { Text("跳转页码") }, enabled = enabled, onClick = { menu = false; showPage() })
                            PageMenuItem(text = { Text("阅读选项") }, enabled = enabled, onClick = { menu = false; showTool(ReaderTool.OPTIONS) })
                            PageMenuItem(text = { Text("隐藏工具栏") }, onClick = { menu = false; hide() })
                        }
                    }
                    ReaderDockAction("下一页", next, Modifier.weight(1f).testTag(if (local) "reader-next" else "online-reader-next"),
                        enabled = enabled && canNext) { ReferenceIcon(ReferenceSymbol.NEXT, Modifier.size(17.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ReaderDockAction(description: String, onClick: () -> Unit, modifier: Modifier,
    enabled: Boolean = true, label: String? = null, icon: @Composable () -> Unit) {
    val ink = if (enabled) ReaderBarInk else ReaderBarMuted.copy(alpha = .4f)
    CompositionLocalProvider(LocalContentColor provides ink) {
        Row(modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
            icon()
            if (label != null) Text(label, style = MaterialTheme.typography.labelMedium, fontSize = 12.sp,
                maxLines = 1, softWrap = false)
        }
    }
}
