package com.flux.manga.ui.pages

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.flux.manga.data.OnlineBookInformation
import com.flux.manga.data.isFinished
import com.flux.manga.data.isReadToEnd
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal data class ShelfUpdateStatus(
    val label: String,
    val newerChapters: Boolean = false,
    val newerCount: Int? = null,
)

private fun shelfUpdateDateLabel(raw: String): String? {
    // Reuse the feed's normalization of calendar dates and local epoch seconds/milliseconds.
    val isoDate = updateDate(raw, suffix = "").takeUnless { it == "日期未提供" } ?: return null
    val date = LocalDate.parse(isoDate, DateTimeFormatter.ISO_LOCAL_DATE)
    val today = LocalDate.now()
    return when {
        date == today -> "今日更新"
        date == today.minusDays(1) -> "昨日更新"
        date.year == today.year -> "${date.monthValue}-${date.dayOfMonth} 更新"
        else -> "$date 更新"
    }
}

/** Compare actual chapter identities in reading order, never local save/read timestamps. */
internal fun shelfUpdateStatus(info: OnlineBookInformation?, chapter: String?, online: Boolean = true): ShelfUpdateStatus {
    if (!online) return ShelfUpdateStatus("本地 CBZ")
    val newer = info?.isReadToEnd != true && info?.chapterGroups?.values?.any { ids ->
        if (chapter.isNullOrBlank()) ids.isNotEmpty()
        else ids.indexOf(chapter).let { index -> index >= 0 && index < ids.lastIndex }
    } == true
    val newerCount = if (!newer || chapter.isNullOrBlank()) null else {
        info?.chapterGroups?.values?.asSequence()?.mapNotNull { ids ->
            val index = ids.indexOf(chapter)
            if (index >= 0 && index < ids.lastIndex) ids.lastIndex - index else null
        }?.maxOfOrNull { it }
    }
    if (info?.isFinished == true) return ShelfUpdateStatus("已完结", newer, newerCount)
    val date = if (info?.contentUpdated == true && info.updated.isNotBlank()) shelfUpdateDateLabel(info.updated) else null
    return ShelfUpdateStatus(date ?: "更新日期未知", newer, newerCount)
}

@Composable
internal fun ShelfUpdateLine(status: ShelfUpdateStatus, fallback: String? = null, modifier: Modifier = Modifier) {
    val displayText = if (status.label == "更新日期未知" && !fallback.isNullOrBlank()) fallback else status.label
    BookMetadataLine(displayText, status.newerChapters, modifier)
}

internal fun shelfReadingLabel(label: String, info: OnlineBookInformation?, chapter: String?, online: Boolean = true): String =
    label + if (shelfUpdateStatus(info, chapter, online).newerChapters) " · 有未看章节" else ""

@Composable
internal fun ShelfUpdateLabel(info: OnlineBookInformation?, chapter: String?, online: Boolean = true) {
    val status = shelfUpdateStatus(info, chapter, online)
    Text(status.label, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
        fontWeight = androidx.compose.ui.text.font.FontWeight.Normal, color = if (status.newerChapters) MaterialTheme.colorScheme.primary else ReadingSurfaceStyle.muted)
}
