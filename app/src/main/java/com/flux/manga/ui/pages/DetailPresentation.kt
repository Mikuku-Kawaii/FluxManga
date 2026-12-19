package com.flux.manga.ui.pages

import com.flux.manga.core.SourceChapter
import com.flux.manga.data.OnlineReadingProgress

internal fun featuredTags(names: List<String>): List<String> {
    val preferred = listOf("奇幻", "日常", "冒险", "科幻", "悬疑", "青春")
    return (preferred.filter { it in names } + names).distinct().take(6)
}

internal data class DetailCatalogEntry(val id: String, val title: String, val description: String = "", val ordinal: Int? = null)
internal fun chapterTitle(title: String, number: Int) = title.takeIf(String::isNotBlank) ?: "第${number}话"
internal fun List<SourceChapter>.withChapterTitles() = mapIndexed { index, chapter ->
    chapter.copy(title = chapterTitle(chapter.title, chapter.ordinal.toInt().takeIf { it > 0 } ?: (index + 1)))
}
internal fun chapterEntries(chapters: List<SourceChapter>) = chapters.withChapterTitles().map {
    DetailCatalogEntry(it.id, it.title, it.pageCount?.let { count -> "$count 页" }.orEmpty(),
        ordinal = it.ordinal.toInt().takeIf { value -> value > 0 })
}
internal fun orderedCatalog(entries: List<DetailCatalogEntry>, reverse: Boolean) = if (reverse) entries.asReversed() else entries
internal fun progressSummary(progress: OnlineReadingProgress?, entries: List<DetailCatalogEntry>): String? = progress?.let {
    val name = entries.firstOrNull { entry -> entry.id == it.chapterId }?.title.orEmpty()
    "上次阅读：" + (if (name.isBlank()) "" else "$name · ") + "第 ${it.ordinal} 页"
}

private const val chapterNumeral = """(?:[0-9]+(?:\.[0-9]+)?|[零〇一二两兩三四五六七八九十百千万萬]+)"""
private val numberedChapter = Regex("""(?:第\s*)?($chapterNumeral)\s*[话話章回集]""")
private val plainChapterNumber = Regex(chapterNumeral)

private val specialChapter = Regex("""(番外篇?|特別篇|特别篇|序章|后记|後記|尾声|最终话|最終話|附录|外传|外傳|短篇|前篇|后篇|後篇|上篇|下篇|Extra|SP)\s*($chapterNumeral)?""", RegexOption.IGNORE_CASE)
private val volumeChapter = Regex("""(?:第\s*)?($chapterNumeral)\s*[卷巻册冊]""")
private val leadingChapterNumber = Regex("""^(?:(?:ch(?:apter)?\.?|#|第)\s*)?([0-9]+(?:\.[0-9]+)?)(?=$|\s|[.、:：-])""", RegexOption.IGNORE_CASE)

/** Catalog only. The full source title is retained in the reader, chapter menu and accessibility label. */
internal fun sourceChapterLabel(title: String): String? {
    val text = java.text.Normalizer.normalize(title.trim(), java.text.Normalizer.Form.NFKC)
    specialChapter.matchAt(text, 0)?.let { return it.value.trim() }
    numberedChapter.find(text)?.let { return it.groupValues[1] + "话" }
    volumeChapter.find(text)?.let { return it.groupValues[1] + "卷" }
    val number = leadingChapterNumber.find(text)?.groupValues?.get(1)
        ?: plainChapterNumber.matchEntire(text)?.value ?: return null
    return number + "话"
}

internal fun readingPosition(progress: OnlineReadingProgress?, entries: List<DetailCatalogEntry>,
    hasMoreChapters: Boolean = false, ordinalAt: (Int) -> Int = { it + 1 }): String? = progress?.let {
    val page = "第${it.ordinal}页"
    if (entries.size <= 1 && !hasMoreChapters) return@let page
    val index = entries.indexOfFirst { entry -> entry.id == it.chapterId }
    if (index < 0) return@let page
    val entry = entries[index]
    val label = sourceChapterLabel(entry.title) ?: "${entry.ordinal ?: ordinalAt(index)}话"
    "$label · $page"
}

internal fun baoziChapterEntries(chapters: List<com.flux.manga.data.BaoziChapter>) = chapters.mapIndexed { index, chapter ->
    DetailCatalogEntry(chapter.id, chapterTitle(chapter.title, index + 1))
}
