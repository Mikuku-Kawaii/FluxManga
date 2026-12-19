package com.flux.manga.data

import com.flux.manga.ui.navigation.PrototypeWorld
import kotlinx.serialization.Serializable

@Serializable
enum class RankingPeriod(val label: String, val copyDateType: String) {
    DAY("日榜", "day"),
    WEEK("周榜", "week"),
    MONTH("月榜", "month"),
    TOTAL("总榜", "total"),
}

internal fun rankingSources(world: PrototypeWorld, period: RankingPeriod): List<String> = when (world) {
    PrototypeWorld.SFW -> when (period) {
        RankingPeriod.DAY -> listOf(CopyMangaEndpoint.SOURCE_ID, PublicWebSite.MANHUAGUI.sourceId, PublicWebSite.GUAZI.sourceId)
        RankingPeriod.WEEK, RankingPeriod.MONTH -> listOf(CopyMangaEndpoint.SOURCE_ID, PublicWebSite.MANHUAGUI.sourceId)
        RankingPeriod.TOTAL -> listOf(
            CopyMangaEndpoint.SOURCE_ID, PublicWebSite.MANHUAGUI.sourceId, PublicWebSite.GUAZI.sourceId,
            PublicWebSite.KUAIKAN.sourceId, BaoziEndpoint.SOURCE_ID,
        )
    }
    PrototypeWorld.NSFW -> when (period) {
        RankingPeriod.DAY, RankingPeriod.MONTH -> listOf(JM_SOURCE, PrivateCatalog.PICA, EH_SOURCE)
        RankingPeriod.WEEK -> listOf(JM_SOURCE, PrivateCatalog.PICA)
        RankingPeriod.TOTAL -> listOf(JM_SOURCE, PrivateCatalog.PICA, EH_SOURCE, PrivateCatalog.EX)
    }
}

internal fun excludedRankingSources(
    world: PrototypeWorld,
    komgaId: String?,
    period: RankingPeriod,
    enabled: (String) -> Boolean,
): List<String> {
    val supported = rankingSources(world, period)
    return aggregateSearchSources(world, komgaId).filter { enabled(it) && it !in supported }
}

internal fun supportsRankedSearch(sourceId: String, period: RankingPeriod): Boolean = when {
    sourceId == PublicWebSite.GUAZI.sourceId -> period == RankingPeriod.DAY || period == RankingPeriod.TOTAL
    isJmSource(sourceId) -> true
    sourceId == PrivateCatalog.PICA || isPicaSource(sourceId) -> period == RankingPeriod.TOTAL
    else -> false
}
