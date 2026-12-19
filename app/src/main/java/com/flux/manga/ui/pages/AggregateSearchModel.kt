package com.flux.manga.ui.pages

import android.app.Application
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flux.manga.data.*
import com.flux.manga.session.WorldSession
import kotlinx.coroutines.*
import java.time.Instant

internal class AggregateSearchModel(private val app: Application, private val session: WorldSession, komgaId: String?) : ViewModel() {
    private val repository = AggregateSearchRepository(app, session, komgaId)
    val library = OnlineLibrary(app, session)
    private val blacklist = TagBlacklistFilter(app, session)
    private val snapshots = repository.sources.associateWith { CatalogPageCache(app, session, "search:$it", source = it) }
    val search = AggregateSearchController(viewModelScope, repository.sources, repository::isActive,
        restore = { source, query -> snapshots.getValue(source).feed(query) },
        save = { source, query, state -> snapshots.getValue(source).saveFeed(query, state) }) { source, query, page ->
            blacklist.apply(com.flux.manga.data.ContentRequests.run(source, com.flux.manga.data.ContentPriority.DETAIL) { repository.search(source, query, page) })
        }
    private val rankedSearches = mutableMapOf<RankingPeriod, AggregateSearchController>()
    fun rankedSearchSources(period: RankingPeriod): List<String> = repository.sources.filter { supportsRankedSearch(it, period) }
    fun unsupportedRankedSearchSources(period: RankingPeriod): List<String> = repository.sources.filterNot { supportsRankedSearch(it, period) }
    fun rankedSearch(period: RankingPeriod): AggregateSearchController = rankedSearches.getOrPut(period) {
        val periodSources = rankedSearchSources(period)
        val periodSnapshots = periodSources.associateWith {
            CatalogPageCache(app, session, "search-rank:${period.name}:$it", source = it)
        }
        AggregateSearchController(viewModelScope, periodSources, repository::isActive,
            restore = { source, query -> periodSnapshots.getValue(source).feed(query) },
            save = { source, query, state -> periodSnapshots.getValue(source).saveFeed(query, state) }) { source, query, page ->
                blacklist.apply(com.flux.manga.data.ContentRequests.run(source, com.flux.manga.data.ContentPriority.DETAIL) {
                    repository.search(source, query, page, ranking = period)
                })
            }
    }
    fun pause() {
        search.pause()
        rankedSearches.values.forEach { it.pause() }
    }
    val historyScope = aggregateSearchScope(repository.sources)

    private val dateStore by lazy { OnlineBookInformationStore(WorldDataStore(app), session) }
    private val dateLoader by lazy { OnlineBookInformationLoader(app, session) }
    private val checkedCache = mutableSetOf<MangaKey>()
    private val attemptedDetails = mutableSetOf<MangaKey>()
    private var lastBudgetQuery: String? = null
    private val dates = mutableStateMapOf<MangaKey, Instant>()
    val updateDates: Map<MangaKey, Instant> get() = dates.toMap()

    /** Only date sort asks for extra data. Copy/Baozi search lists omit dates, so
     * use their existing detail loader for a small number of top matches. */
    suspend fun loadUpdateDates(query: String, cards: List<MangaCard>) {
        if (lastBudgetQuery != query) {
            attemptedDetails.clear()
            lastBudgetQuery = query
        }
        val eligible = cards.filter { card ->
            val source = card.key.sourceId
            !source.startsWith("komga-") && !isEhSource(source) && !isExSource(source) && searchUpdateTime(card) == null
        }
        val uncached = eligible.map { it.key }.filterNot(checkedCache::contains)
        if (uncached.isNotEmpty()) {
            val cached = try { dateStore.readContentUpdates(uncached) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { emptyMap() }
            currentCoroutineContext().ensureActive()
            if (!repository.isActive()) return
            checkedCache.addAll(uncached)
            cached.forEach { (key, raw) -> searchUpdateTime(raw)?.let { dates[key] = it } }
        }
        val providers = search.sources.mapNotNull { SourceKind.of(it) }.distinct().filter { it == SourceKind.COPY || it == SourceKind.BAOZI }
        val budget = if (providers.size == 1) 8 else 4
        val remaining = providers.associateWith { provider ->
            (budget - attemptedDetails.count { SourceKind.of(it.sourceId) == provider }).coerceAtLeast(0)
        }.toMutableMap()
        val candidates = eligible.mapNotNull { card ->
            val key = card.key
            if (key in dates || key in attemptedDetails) return@mapNotNull null
            val provider = SourceKind.of(key.sourceId) ?: return@mapNotNull null
            val available = remaining[provider]?.takeIf { it > 0 } ?: return@mapNotNull null
            remaining[provider] = available - 1
            key
        }
        for (batch in candidates.chunked(2)) {
            // Apply completed lookups together so individual responses do not shuffle the grid.
            val resolved = coroutineScope {
                batch.map { key ->
                    async {
                        try {
                            val info = withContext(ContentPriorityContext(ContentPriority.PRELOAD)) {
                                dateLoader.load(key.sourceId, key.mangaId, refreshMetadata = true,
                                    loadCover = false, loadChapters = false).info
                            }
                            key to info.takeIf { it.contentUpdated && it.detailsReady }?.updated?.let(::searchUpdateTime)
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { key to null }
                    }
                }.awaitAll()
            }
            currentCoroutineContext().ensureActive()
            if (!repository.isActive()) return
            resolved.forEach { (key, date) ->
                attemptedDetails.add(key)
                if (date != null) dates[key] = date
            }
        }
    }
}
