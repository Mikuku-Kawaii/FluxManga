package com.flux.manga.ui.pages

import com.flux.manga.data.MangaCard
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

internal enum class SearchResultOrder(val label: String, val rankingPeriod: com.flux.manga.data.RankingPeriod? = null) {
    MIXED("综合"),
    UPDATED("最近更新"),
    DAY("日榜", com.flux.manga.data.RankingPeriod.DAY),
    WEEK("周榜", com.flux.manga.data.RankingPeriod.WEEK),
    MONTH("月榜", com.flux.manga.data.RankingPeriod.MONTH),
    TOTAL("总榜", com.flux.manga.data.RankingPeriod.TOTAL),
}

internal data class RankedMangaCard(val card: MangaCard, val rank: Int)

internal fun currentRankingSeed(period: com.flux.manga.data.RankingPeriod): String =
    "${period.name}:${LocalDate.now(catalogZone)}"

/** Align results by per-source rank from unfiltered lists so blocked titles keep original rank numbers. */
internal fun rankingResultCards(
    sources: List<String>,
    results: Map<String, DiscoveryFeedState>,
    seedKey: String,
): List<RankedMangaCard> {
    if (sources.isEmpty()) return emptyList()
    if (sources.size == 1) {
        val state = results[sources.single()] ?: return emptyList()
        val allowed = state.cards.associateBy { it.key }
        val base = state.unfilteredCards.ifEmpty { state.cards }.distinctBy { it.key }
        return base.mapIndexedNotNull { index, card ->
            allowed[card.key]?.let { RankedMangaCard(it, index + 1) }
        }
    }
    val entries = sources.map { source ->
        val state = results[source]
        val allowed = state?.cards?.associateBy { it.key }.orEmpty()
        val base = state?.let { it.unfilteredCards.ifEmpty { it.cards } }.orEmpty().distinctBy { it.key }
        base to allowed
    }
    val rounds = entries.maxOfOrNull { it.first.size } ?: return emptyList()
    var start = Math.floorMod(seedKey.hashCode(), entries.size)
    return buildList {
        repeat(rounds) { rankIndex ->
            for (offset in entries.indices) {
                val (base, allowed) = entries[(start + offset) % entries.size]
                val card = base.getOrNull(rankIndex)?.let { allowed[it.key] }
                if (card != null) {
                    add(RankedMangaCard(card, rankIndex + 1))
                }
            }
            start = (start + 1) % entries.size
        }
    }.distinctBy { it.card.key }
}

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
