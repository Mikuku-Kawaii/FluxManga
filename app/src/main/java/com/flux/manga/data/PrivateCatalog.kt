package com.flux.manga.data

import android.content.Context
import android.graphics.Bitmap
import com.flux.manga.core.*
import com.flux.manga.session.WorldSession
import com.flux.manga.ui.navigation.PrototypeWorld
import kotlinx.coroutines.*
import java.io.IOException

internal data class PrivateCatalogUpdate(val date: String, val chapter: String, val chapterCount: Long?)

internal data class PrivateCatalogTag(val name: String, val query: String, val category: Boolean = false)

/** Display feeds share the existing paginator; returned works retain their actual account identity.
 * Each request owns and closes its private client, including cancellation and background revocation. */
internal class PrivateCatalog(private val app: Context, private val session: WorldSession) {
    private val identity = session.identity.value
    private val data = WorldDataStore(app)
    companion object {
        const val PICA = "picacg-unconfigured"
        const val EX = "exhentai-unconfigured"
        val feeds = listOf(JM_SOURCE, PICA, EH_SOURCE, EX)
    }
    private fun active() {
        if (identity.world != PrototypeWorld.NSFW || !session.accepts(identity) || !session.state.value.foreground) throw CancellationException()
    }
    private fun card(source: String, id: String, title: String, author: String = "") = MangaCard(MangaKey(PrototypeWorld.NSFW, source, id), title, null, true, author = author)
    private fun next(page: Int?) = page?.let { SourceContinuation.Next(SourcePageRequest.Page(it.toUInt())) } ?: SourceContinuation.End
    suspend fun load(feed: String, query: String, page: SourcePageRequest, mode: String = "search",
        ranking: RankingPeriod? = null): SourceCardPage {
        val rankedSearch = if (mode == "search") ranking else null
        if (rankedSearch != null && !supportsRankedSearch(feed, rankedSearch)) throw SourceException.Unsupported(SourceOperation.SEARCH)
        return readPage(feed, page,
            jm = { client, number ->
                when (mode) {
                    "recommendations" -> client.recommendations()
                    "updates" -> client.catalog(number)
                    "category" -> client.catalog(number, category = query)
                    else -> if (rankedSearch != null) {
                        val order = when (rankedSearch) {
                            RankingPeriod.DAY -> "mv_t"
                            RankingPeriod.WEEK -> "mv_w"
                            RankingPeriod.MONTH -> "mv_m"
                            RankingPeriod.TOTAL -> "mv"
                        }
                        client.search(query, number, order = order)
                    } else client.search(query, number)
                }
            },
            pica = { client, number ->
                when (mode) {
                    "recommendations" -> client.recommendations()
                    "updates" -> client.catalog("", number)
                    "category" -> client.catalog(query, number)
                    else -> if (rankedSearch != null) {
                        if (rankedSearch != RankingPeriod.TOTAL) throw SourceException.Unsupported(SourceOperation.SEARCH)
                        client.search(query, number, sort = "vd")
                    } else client.search(query, number)
                }
            },
            gallery = { client, cursor -> client.browse(false, query, "all", cursor) },
        )
    }

    suspend fun loadRanking(feed: String, period: RankingPeriod, page: SourcePageRequest): SourceCardPage =
        readPage(feed, page,
            jm = { client, number ->
                val order = when (period) {
                    RankingPeriod.DAY -> "mv_t"
                    RankingPeriod.WEEK -> "mv_w"
                    RankingPeriod.MONTH -> "mv_m"
                    RankingPeriod.TOTAL -> "mv"
                }
                client.catalog(number, order = order)
            },
            pica = { client, number ->
                if (period != RankingPeriod.TOTAL && number != 1) throw SourceException.InvalidRequest()
                when (period) {
                    RankingPeriod.DAY -> client.rank("H24")
                    RankingPeriod.WEEK -> client.rank("D7")
                    RankingPeriod.MONTH -> client.rank("D30")
                    RankingPeriod.TOTAL -> client.catalog("", number, sort = "vd")
                }
            },
            gallery = { client, cursor -> client.ranking(period, cursor) },
        )

    private suspend fun readPage(
        feed: String,
        page: SourcePageRequest,
        jm: suspend (JmClient, Int) -> JmPage,
        pica: suspend (PicaClient, Int) -> PicaPage<PicaBook>,
        gallery: suspend (EhClient, String?) -> EhBatch,
    ): SourceCardPage = coroutineScope {
        ensureActive(); active()
        fun number() = when (page) {
            SourcePageRequest.Start -> 1
            is SourcePageRequest.Page -> page.number.toInt().also { if (it < 1) throw SourceException.InvalidRequest() }
            else -> throw SourceException.InvalidRequest()
        }
        val result = when {
            isJmSource(feed) -> {
                val config = JmStore(app, session).settings()
                if (feed != JM_SOURCE && feed != config.account?.source) throw IOException("请登录原账号")
                JmClient(session, config, config.account?.source ?: JM_SOURCE, this).use { client ->
                    val batch = jm(client, number())
                    SourceCardPage(batch.books.map { card(client.source, it.id, it.title, it.author).copy(updatedAt = it.updatedAt.takeIf(String::isNotBlank)) }, next(batch.next))
                }
            }
            feed == PICA || isPicaSource(feed) -> {
                val account = PicaStore(app, session).account() ?: throw IOException("登录后可加载作品，请前往图源管理")
                if (feed != PICA && feed != account.source) throw IOException("请登录原账号")
                PicaClient(session, account, this, session.picaAccount(app)).use { client ->
                    val batch = pica(client, number())
                    SourceCardPage(batch.items.map { card(account.source, it.id, it.title, it.author).copy(
                        updatedAt = it.updatedAt.takeIf(String::isNotBlank), coverUrl = it.cover.takeIf(String::isNotBlank),
                        sourceTags = (it.tags + it.categories).takeIf { _ -> it.tagsKnown }) }, next(batch.next))
                }
            }
            feed == EH_SOURCE || feed == EX -> {
                val site = if (feed == EX) GallerySite.EX else GallerySite.EH
                val config = EhStore(app, session, site).settings()
                if (site == GallerySite.EX && config.account == null) throw IOException("请先在图源管理独立登录 ExHentai")
                EhClient(session, config.account, this, site).use { client ->
                    val batch = gallery(client, (page as? SourcePageRequest.Cursor)?.token)
                    SourceCardPage(batch.books.map { card(site.source(config.account), it.id, it.title).copy(coverUrl = it.cover.takeIf(String::isNotBlank)) },
                        batch.next?.let { SourceContinuation.Next(SourcePageRequest.Cursor(it)) } ?: SourceContinuation.End)
                }
            }
            else -> throw SourceException.InvalidRequest()
        }
        ensureActive(); active(); result
    }
    /** Reuse the existing directory contracts for visible home cards; never count image pages as episodes. */
    suspend fun update(card: MangaCard): PrivateCatalogUpdate = coroutineScope {
        active()
        val result = if (isPicaSource(card.key.sourceId)) {
            val account = PicaStore(app, session).account()?.takeIf { it.source == card.key.sourceId }
                ?: throw IOException("请登录原账号")
            PicaClient(session, account, this, session.picaAccount(app)).use { client ->
                val book = client.detail(card.key.mangaId)
                PrivateCatalogUpdate(book.updatedAt, "", book.chapterCount?.toLong()
                    ?: client.allChapters(card.key.mangaId).distinctBy { it.order }.size.toLong())
            }
        } else {
            val settings = JmStore(app, session).settings()
            if (card.key.sourceId != JM_SOURCE && card.key.sourceId != settings.account?.source) throw IOException("请登录原账号")
            JmClient(session, if (card.key.sourceId == JM_SOURCE) settings.copy(account = null) else settings, card.key.sourceId, this).use { client ->
                val book = client.detail(card.key.mangaId)
                PrivateCatalogUpdate(book.updatedAt, book.chapters.lastOrNull()?.title.orEmpty(),
                    book.chapters.distinctBy { it.id }.size.toLong())
            }
        }
        ensureActive(); active(); result
    }
    suspend fun tags(feed: String): List<PrivateCatalogTag> = coroutineScope {
        active()
        val result = when (feed) {
            JM_SOURCE -> {
                val config = JmStore(app, session).settings()
                JmClient(session, config, config.account?.source ?: JM_SOURCE, this).use { it.tags() }
            }
            PICA -> {
                val account = PicaStore(app, session).account() ?: throw IOException("登录后可读取分类，请前往图源管理")
                PicaClient(session, account, this, session.picaAccount(app)).use { client ->
                    client.categories().map { PrivateCatalogTag(it, it, category = true) }
                }
            }
            else -> error("Unsupported tag directory")
        }
        ensureActive(); active(); result
    }
    suspend fun cover(source: String, id: String, coverUrl: String? = null): Bitmap = ContentRequests.run(source, ContentPriority.COVER) { coroutineScope {
        active()
        when {
            isJmSource(source) -> {
                val config = JmStore(app, session).settings()
                if (source != JM_SOURCE && source != config.account?.source) throw IOException("请登录原账号")
                JmClient(session, if (source == JM_SOURCE) config.copy(account = null) else config, source, this).use { jmCover(data, session, it, id) }
            }
            isPicaSource(source) -> {
                val account = PicaStore(app, session).account()?.takeIf { it.source == source } ?: throw IOException("请登录原账号")
                PicaClient(session, account, this, session.picaAccount(app)).use { picaCover(data, session, it, id, coverUrl = coverUrl) }
            }
            else -> {
                val site = GallerySite.forSource(source)
                val config = EhStore(app, session, site).settings()
                if (source != EH_SOURCE && source != site.source(config.account)) throw IOException("请登录原账号")
                EhClient(session, if (source == EH_SOURCE) null else config.account, this, site).use { ehCover(data, session, it, id, coverUrl = coverUrl) }
            }
        }
    } }
}
