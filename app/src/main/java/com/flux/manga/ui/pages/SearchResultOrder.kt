package com.flux.manga.ui.pages

import com.flux.manga.data.MangaCard
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

internal enum class SearchResultOrder(val label: String) { MIXED("综合"), UPDATED("最近更新") }

/** Keep each provider's relevance order and rotate which provider opens each round. */
internal fun searchResultCards(sources: List<String>, state: AggregateSearchState): List<MangaCard> {
    val lists = sources.map { state.results[it]?.cards.orEmpty() }
    val rounds = lists.maxOfOrNull { it.size } ?: return emptyList()
    var start = Math.floorMod(state.query.hashCode(), lists.size)
    return buildList {
        repeat(rounds) { rank ->
            for (offset in lists.indices) {
                lists[(start + offset) % lists.size].getOrNull(rank)?.let(::add)
            }
            start = (start + 1) % lists.size
        }
    }.distinctBy { it.key }
}

private val catalogZone = ZoneOffset.ofHours(8)

internal fun searchUpdateTime(raw: String?): Instant? {
    val text = raw?.trim()?.takeIf { it.length in 10..64 } ?: return null
    return try {
        val numeric = text.toLongOrNull()
        if (numeric != null) return when (text.length) {
            10 -> Instant.ofEpochSecond(numeric).takeIf { numeric > 0 }
            13 -> Instant.ofEpochMilli(numeric).takeIf { numeric > 0 }
            else -> null
        }
        if (text.length == 10) return LocalDate.parse(text).atStartOfDay().toInstant(catalogZone)
        val iso = if (text[10] == ' ') text.replaceRange(10, 11, "T") else text
        if (iso.endsWith('Z', ignoreCase = true) || iso.indexOfAny(charArrayOf('+', '-'), startIndex = 11) >= 0) {
            OffsetDateTime.parse(iso).toInstant()
        } else LocalDateTime.parse(iso).toInstant(catalogZone)
    } catch (_: DateTimeException) { null }
}

// Komga's list timestamp describes metadata changes, so it is not comparable to a chapter update.
internal fun searchUpdateTime(card: MangaCard): Instant? =
    if (card.key.sourceId.startsWith("komga-")) null else searchUpdateTime(card.updatedAt)

internal fun Instant.searchUpdateLabel(): String = "${atOffset(catalogZone).toLocalDate()} 更新"
