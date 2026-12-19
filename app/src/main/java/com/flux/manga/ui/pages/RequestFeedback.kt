package com.flux.manga.ui.pages

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.flux.manga.R
import com.flux.manga.ui.LucideIcon
import kotlinx.coroutines.delay

internal enum class NoticeTone { INFO, ERROR, SUCCESS }

internal class RequestNotice(
    val id: Long,
    val message: String,
    val tone: NoticeTone = NoticeTone.INFO,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
)

/** Coalesce repeated messages from recomposition or list recycling for a short time. */
internal class RequestFeedbackState {
    private val recent = mutableMapOf<String, Long>()
    private val queue = ArrayDeque<RequestNotice>()
    private var nextId = 0L
    var notice by mutableStateOf<RequestNotice?>(null)
        private set

    fun show(message: String) = show(message, NoticeTone.INFO)

    fun show(message: String, tone: NoticeTone = NoticeTone.INFO, actionLabel: String? = null,
        onAction: (() -> Unit)? = null) {
        if (message.isBlank()) return
        val now = SystemClock.elapsedRealtime()
        recent.entries.removeAll { now - it.value >= 4_000L }
        if (message in recent) return
        recent[message] = now
        val created = RequestNotice(++nextId, message, tone, actionLabel, onAction)
        if (notice == null) {
            notice = created
        } else if (created.message != notice?.message && queue.none { it.message == created.message }) {
            if (queue.size >= 3) queue.removeFirst()
            queue.addLast(created)
        }
    }

    fun beginAttempt() { recent.clear(); leaveRoute() }
    fun reset() = beginAttempt()
    fun leaveRoute() { queue.clear(); notice = null }
    fun dismiss(current: RequestNotice) { if (notice === current) notice = queue.removeFirstOrNull() }
}

internal val LocalRequestFeedback = staticCompositionLocalOf<RequestFeedbackState?> { null }
internal val LocalPersistentReadFeedback = staticCompositionLocalOf { false }

@Composable
internal fun feedbackAttempt(action: () -> Unit): () -> Unit {
    val feedback = LocalRequestFeedback.current
    return { feedback?.beginAttempt(); action() }
}

@Composable
internal fun ToastEffect(message: String?, tone: NoticeTone = NoticeTone.ERROR, busy: Boolean = false,
    actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val feedback = LocalRequestFeedback.current
    val currentAction by rememberUpdatedState(onAction)
    LaunchedEffect(feedback, message, tone, busy, actionLabel) {
        if (!message.isNullOrBlank() && !busy) {
            if (actionLabel == null) feedback?.show(message, tone)
            else feedback?.show(message, tone, actionLabel) { currentAction?.invoke() }
        }
    }
}

/** Informational text and explicitly persistent read failures stay in their original layout. */
@Composable
internal fun RequestFeedback(text: String, modifier: Modifier = Modifier,
    color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip,
    failure: Boolean = true, busy: Boolean = false, persistent: Boolean = LocalPersistentReadFeedback.current) {
    val feedback = LocalRequestFeedback.current
    LaunchedEffect(feedback, text, failure, busy, persistent) {
        val tone = if (failure) NoticeTone.ERROR else NoticeTone.INFO
        if (failure && !busy && !persistent) feedback?.show(text, tone)
    }
    if (!failure || (persistent && !busy)) Text(text, modifier, color = color, style = style, maxLines = maxLines, overflow = overflow)
}

@Composable
internal fun RequestFeedbackHost(state: RequestFeedbackState, active: Boolean, route: Any?,
    motionEnabled: Boolean, content: @Composable () -> Unit) {
    LaunchedEffect(state, active, route) { state.leaveRoute() }
    CompositionLocalProvider(LocalRequestFeedback provides state) {
        content()
        val notice = state.notice
        if (active && notice != null) key(state, notice.id) {
            val opacity = remember { Animatable(if (motionEnabled) 0f else 1f) }
            var closing by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(if (notice.actionLabel != null) 4_500L else 3_000L)
                closing = true
            }
            LaunchedEffect(closing, motionEnabled) {
                val target = if (closing) 0f else 1f
                if (motionEnabled) opacity.animateTo(target, tween(if (closing) 160 else 180))
                else opacity.snapTo(target)
                if (closing) state.dismiss(notice)
            }
            val density = LocalDensity.current
            val top = WindowInsets.statusBars.getTop(density) + with(density) { 10.dp.roundToPx() }
            val position = remember(top) { object : PopupPositionProvider {
                override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                    layoutDirection: LayoutDirection, popupContentSize: IntSize) =
                    IntOffset((windowSize.width - popupContentSize.width) / 2, top)
            } }
            Popup(popupPositionProvider = position, onDismissRequest = { closing = true },
                properties = PopupProperties(focusable = false, dismissOnBackPress = false,
                    dismissOnClickOutside = false, securePolicy = SecureFlagPolicy.Inherit)) {
                val colors = MaterialTheme.colorScheme
                val error = notice.tone == NoticeTone.ERROR
                val iconTint = if (colors.inverseSurface.luminance() < .5f) {
                    if (error) Color(0xFFFF7A7A) else colors.inversePrimary
                } else {
                    if (error) colors.error else colors.primary
                }
                Surface(Modifier.padding(horizontal = 16.dp).widthIn(min = 160.dp, max = 380.dp).graphicsLayer {
                    alpha = opacity.value
                    translationY = -12.dp.toPx() * (1f - opacity.value)
                }.semantics { liveRegion = LiveRegionMode.Polite },
                    shape = RoundedCornerShape(22.dp), shadowElevation = 4.dp,
                    color = colors.inverseSurface, contentColor = colors.inverseOnSurface,
                    border = BorderStroke(Dp.Hairline, colors.onSurface.copy(alpha = .08f))) {
                    Box(contentAlignment = Alignment.Center) {
                        // Keep the close label separate so it cannot replace the message in the live region.
                        Spacer(Modifier.matchParentSize().clickable(role = Role.Button, onClick = { closing = true })
                            .semantics { contentDescription = "关闭提示" })
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            LucideIcon(if (notice.tone == NoticeTone.SUCCESS) R.drawable.lucide_check else R.drawable.lucide_info,
                                Modifier.size(16.dp).rotate(if (error) 180f else 0f), iconTint)
                            Text(notice.message, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall,
                                color = colors.inverseOnSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            notice.actionLabel?.let { label ->
                                Text(label, Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                                    state.beginAttempt()
                                    notice.onAction?.invoke()
                                }.padding(horizontal = 8.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelMedium, color = colors.inversePrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** An indeterminate request has no percentage. */
@Composable
internal fun RequestLoading() {
    Row(Modifier.padding(vertical = 4.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (LocalReferenceMotionEnabled.current) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp)
        Text("处理中…", style = MaterialTheme.typography.bodySmall, color = ReadingSurfaceStyle.muted)
    }
}
