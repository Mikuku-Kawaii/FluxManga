package com.flux.manga.data

import android.content.Context
import com.flux.manga.core.SourceException
import com.flux.manga.core.SourceOperation
import com.flux.manga.core.SourcePageRequest
import com.flux.manga.session.WorldSession
import com.flux.manga.ui.navigation.PrototypeWorld
import kotlinx.coroutines.*

internal fun aggregateSearchSources(world: PrototypeWorld, komgaId: String?) =
    if (world == PrototypeWorld.NSFW) PrivateCatalog.feeds
    else listOfNotNull(komgaId, CopyMangaEndpoint.SOURCE_ID, BaoziEndpoint.SOURCE_ID) + PublicWebSite.sources

/** Thin adapter over the existing source clients; no global client, credential or database owner. */
internal class AggregateSearchRepository(private val context: Context, private val session: WorldSession, komgaId: String?) {
    private val identity = session.identity.value
    private val privateCatalog = if (identity.world == PrototypeWorld.NSFW) PrivateCatalog(context, session) else null
    val sources = aggregateSearchSources(identity.world, komgaId).filter(SourceSelection(context, identity.world)::enabled)
    private val komga = komgaId?.let { KomgaAccess(context, session, it) }
    fun isActive() = session.accepts(identity)
    private suspend fun ensureSession() {
        currentCoroutineContext().ensureActive()
        if (!isActive()) throw CancellationException("Expired search session")
    }
    suspend fun search(source: String, query: String, page: SourcePageRequest, ranking: RankingPeriod? = null): SourceCardPage {
        ensureSession()
        if (ranking != null && !supportsRankedSearch(source, ranking)) throw SourceException.Unsupported(SourceOperation.SEARCH)
        val author = authorSearchName(query)
        val keyword = author ?: query
        val result = if (privateCatalog != null) {
            val privateQuery = if (author != null && (source == EH_SOURCE || source == PrivateCatalog.EX))
                "artist:\"${author.replace("\"", "")}\"" else keyword
            privateCatalog.load(source, privateQuery, page, ranking = ranking)
        } else if (isPublicWebSource(source)) {
            session.publicWebSources.client(source).search(keyword, page, ranking = ranking)
        } else if (source == BaoziEndpoint.SOURCE_ID) {
            val client = withContext(Dispatchers.IO) { session.baoziSources.client(context) }
            client.source.search(keyword, page, ranking = ranking)
        } else if (source == CopyMangaEndpoint.SOURCE_ID) {
            val client = withContext(Dispatchers.IO) { session.copyMangaSources.client() }
            client.search(query, page)
        } else {
            val access = requireNotNull(komga)
            require(source == access.sourceId)
            access.client().search(keyword, page)
        }
        ensureSession()
        return result
    }

    suspend fun ranking(source: String, period: RankingPeriod, page: SourcePageRequest): SourceCardPage {
        val result = withContext(Dispatchers.IO) {
            if (!isActive() || source !in rankingSources(identity.world, period))
                throw SourceException.Unsupported(SourceOperation.RECOMMENDATIONS)
            when {
                privateCatalog != null -> privateCatalog.loadRanking(source, period, page)
                source == CopyMangaEndpoint.SOURCE_ID -> session.copyMangaSources.client().ranks(period, page)
                source == BaoziEndpoint.SOURCE_ID -> session.baoziSources.client(context).source.ranking(period, page)
                else -> session.publicWebSources.client(source).ranking(period, page)
            }
        }
        ensureSession()
        return result
    }
}
