package com.flux.manga.ui.pages

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import com.flux.manga.ui.glass.WorldColors
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.flux.manga.core.*
import com.flux.manga.data.*
import com.flux.manga.session.WorldSession
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

internal data class OnlineReaderState(
    val pages: List<SourcePageResource> = emptyList(), val index: Int = 0,
    val mode: ReadingMode = ReadingMode.LTR, val modeExplicit: Boolean = false, val loading: Boolean = false,
    val error: String? = null, val saveError: String? = null, val saved: Boolean = true,
    val fraction: Float = 0f, val jumpRevision: Int = 0,
    val chapters: List<SourceChapter> = emptyList(), val chapterNext: SourceContinuation = SourceContinuation.Next(SourcePageRequest.Start),
    val boundaryMessage: String? = null, val chapterBusy: Boolean = false, val chapterError: String? = null, val offlineIds: Set<String> = emptySet(),
    val nextBusy: Boolean = false, val nextError: String? = null, val atSeriesEnd: Boolean = false,
    val nextRequested: Boolean = false,
    val cacheNotice: String? = null, val storagePaused: Boolean = false,
)

internal class OnlineReaderModel(app: Application, val session: WorldSession, private val sourceId: String,
    mangaId: String, private val requestedChapter: String?, private val savedState: SavedStateHandle, val offlineOnly: Boolean = false,
    val syntheticPrivate: Boolean = false, syntheticNamespace: String = SyntheticPrivateReaderRepository.admissionNamespace
        ?: SyntheticPrivateReaderRepository.NAMESPACE,
    readerRepository: ReaderRepository? = null, private val data: WorldDataStore = WorldDataStore(app)) : AndroidViewModel(app) {
    private val baozi = isBaoziSource(sourceId)
    private val copy = isCopySource(sourceId)
    val gallery = isEhSource(sourceId) || isExSource(sourceId)
    private var galleryPrefetchAfter = 0L
    val privateContent = syntheticPrivate || isPrivateComicSource(sourceId)
    fun failure(error: Exception) = if (syntheticPrivate) "合成图片读取失败，可重试" else if (gallery) ehFailure(error, GallerySite.forSource(sourceId)) else if (isPicaSource(sourceId)) picaFailure(error) else if (isJmSource(sourceId)) jmFailure(error) else if (isPublicWebSource(sourceId)) publicWebFailure(error, sourceId) else if (baozi) baoziFailure(error) else if (copy) copyMangaFailure(error) else komgaFailure(error)
    private val cacheSession = savedState.get<String>("reader-cache-session") ?: java.util.UUID.randomUUID().toString()
        .also { savedState["reader-cache-session"] = it }
    private val previewFiles = ReaderEncodedCache(data, cacheSession)
    val repository: ReaderRepository = readerRepository ?: if (syntheticPrivate) SyntheticPrivateReaderRepository(app, session, syntheticNamespace)
        else if (offlineOnly && isPrivateComicSource(sourceId)) PrivateOfflineReader(app, session, sourceId, mangaId)
        else if (isJmSource(sourceId)) JmReaderRepository(app, session, sourceId, mangaId, cacheSession)
        else if (isPicaSource(sourceId)) PicaReaderRepository(app, session, sourceId, mangaId, cacheSession)
        else if (isEhSource(sourceId) || isExSource(sourceId)) EhReaderRepository(app, session, sourceId, mangaId, cacheSession)
        else OnlineReaderRepository(app, session, sourceId, mangaId, offlineOnly = offlineOnly, cacheSession = cacheSession)
    private val identity = session.identity.value
    private val mangaKey = repository.mangaKey
    private val mutable = MutableStateFlow(OnlineReaderState())
    val state = mutable.asStateFlow()
    private var loadJob: Job? = null
    private var loaded = false
    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val writeLock = Mutex()
    private var revision = 0L
    private data class ProgressWrite(val page: SourcePageResource, val mode: ReadingMode, val fraction: Float, val explicit: Boolean)
    private var pending: ProgressWrite? = null
    private val pendingChapters = linkedMapOf<String, Pair<Long, ProgressWrite>>()
    private var visibleLoaded: String? = null
    private val loadedTiles = mutableSetOf<String>()
    private var saveDelay: Job? = null
    private var chapterJob: Job? = null
    private var retryChapter: String? = null
    private var retryAtEnd = false
    private var retryResume = true
    private var retryDirection: Int? = null
    private var nextJob: Job? = null
    private var resolvingNextDirectory = false
    private var nextTicket = 0L
    private var nextAttempt: String? = null
    private var nextPriority: ContentPriorityContext? = null
    private var viewport: ReaderImageViewport? = null
    private var nearbyOnly = true
    private var displayedChapter: String? = null
    private var bufferedChapter: String? = null
    private var terminalChapter: String? = null
    private var endViewportKey: String? = null
    private var pendingEnd: SourcePageResource? = null
    private var savedEnd: String? = null
    private val bookInformation = OnlineBookInformationStore(data, session)
    fun endPageShown(page: SourcePageResource?, top: Int = 0) {
        endViewportKey = page?.let { "${it.chapterId}:${it.id}:$top" }
        if (page != null && displayedSpreadTail(state.value) != null) prefetchNext(continuousReading)
        recordBookEnd()
    }
    private fun recordBookEnd() {
        if (syntheticPrivate || !repository.isActive() || !session.state.value.foreground || state.value.loading) return
        val last = state.value.pages.lastOrNull() ?: return
        val key = endViewportKey ?: return
        if (last.chapterId != terminalChapter || !key.startsWith("${last.chapterId}:${last.id}:") || key !in loadedTiles) return
        if (savedEnd == pageIdentity(last) || pendingEnd == last) return
        pendingEnd = last
        mutable.value = state.value.copy(saved = false)
        flush()
    }
    private var continuousReading = true
    private fun pageIdentity(page: SourcePageResource) = "${page.chapterId}:${page.id}"
    private val previewPrefix = if (isJmSource(sourceId)) "preview-jm-v2" else "preview"
    private fun previewKey(key: ReaderBitmapKey) = ResourceKey(
        SampleKey(identity.world, mangaKey.sourceId, mangaKey.mangaId),
        "$previewPrefix:${key.chapter.length}:${key.chapter}${key.page.length}:${key.page}:${key.width}:${key.top}:${key.bottom}")
    private fun activeEpoch(): Long? = session.state.value.let {
        if (it.foreground && repository.isActive()) it.visibilityEpoch else null
    }
    suspend fun cachedBookTitle(): String? {
        if (syntheticPrivate) return null
        val epoch = activeEpoch() ?: return null
        val title = readDisplayCache { bookInformation.read(sourceId, mangaKey.mangaId)?.title }
        return title?.takeIf { it.isNotBlank() && activeEpoch() == epoch }
    }
    private val images = ReaderTileImages(viewModelScope, previewFiles, ::previewKey, ::activeEpoch) { failure ->
        if (failure is ReaderStorageFullException) prefetchFailed(failure)
        else mutable.value = state.value.copy(cacheNotice = "预览缓存未保存，当前图片仍可阅读；请检查剩余空间")
    }
    fun cachedBitmap(key: ReaderBitmapKey) = images.cached(key)
    fun cachedPreview(key: ReaderBitmapKey, spreadWidth: Int? = null) = images.cachedPreview(key, spreadWidth)
    suspend fun preview(key: ReaderBitmapKey) = images.preview(key)
    suspend fun image(page: SourcePageResource, key: ReaderBitmapKey) = images.image(key) {
        val pageKey = page.chapterId to page.id
        if (sizing.contains(pageKey)) preparePage(page)
        try { repository.image(page, key.width, key.top, key.bottom) }
        catch (failure: IOException) { encodedSizes.remove(pageKey); throw failure }
    }

    private val sizing = ReaderRequests<Pair<String, String>, Pair<Int, Int>>(viewModelScope)
    private val encodedSizes = mutableMapOf<Pair<String, String>, Pair<Int, Int>>()
    suspend fun preparePage(page: SourcePageResource, publishSize: Boolean = true): SourcePageResource {
        val key = page.chapterId to page.id
        val size = encodedSizes[key] ?: sizing.get(key) {
            val epoch = activeEpoch() ?: throw CancellationException()
            val measured = repository.dimensions(page)
            currentCoroutineContext().ensureActive()
            if (activeEpoch() != epoch) throw CancellationException()
            encodedSizes[key] = measured
            measured
        }
        if (publishSize) dimensions(page, size)
        return if (page.width == size.first.toUInt() && page.height == size.second.toUInt()) page
            else page.copy(width = size.first.toUInt(), height = size.second.toUInt())
    }

    fun prefetchFailed(failure: Exception) {
        if (gallery && isGalleryLimited(failure)) {
            galleryPrefetchAfter = android.os.SystemClock.elapsedRealtime() + 60_000L
        }
        if (failure is ReaderStorageFullException) mutable.value = state.value.copy(cacheNotice = failure.message, storagePaused = true)
    }
    fun retryStorage() {
        if (state.value.storagePaused) {
            nextAttempt = null
            mutable.value = state.value.copy(cacheNotice = null, storagePaused = false)
        }
    }
    private fun prefetchPaused() = state.value.storagePaused || (gallery && android.os.SystemClock.elapsedRealtime() < galleryPrefetchAfter)

    private fun canWarm(index: Int) = !prefetchPaused() && (!nearbyOnly || index in (state.value.index - 2)..(state.value.index + 2))

    suspend fun warmPagedPage(index: Int, page: SourcePageResource, width: Int) {
        if (canWarm(index)) image(page, ReaderBitmapKey(page.chapterId, page.id, width, 0, null))
    }

    suspend fun warmTile(tile: OnlineTile, width: Int, previewOnly: Boolean) {
        if (!canWarm(tile.index)) return
        if (tile.bottom == null) { preparePage(tile.page); return }
        val key = tile.bitmapKey(width)
        if (previewOnly) images.warmPreview(key) { repository.image(tile.page, READER_PREVIEW_WIDTH, tile.top, tile.bottom) }
        else image(tile.page, key)
    }

    /** Cache only the chapter the reader has entered, without decoding full-size bitmaps. */
    suspend fun prefetchCurrentChapter(nearbyOnly: Boolean = false) {
        if (offlineOnly || prefetchPaused()) return
        val initial = state.value
        val chapter = initial.pages.getOrNull(initial.index)?.chapterId ?: return
        val nearby = (initial.index - 2)..(initial.index + 2)
        val remaining = initial.pages.filterIndexed { index, page -> page.chapterId == chapter && (!(nearbyOnly || gallery) || index in nearby) }.toMutableList()
        fun active() {
            repository.active()
            val current = state.value
            if (!session.state.value.foreground || current.loading ||
                current.pages.getOrNull(current.index)?.chapterId != chapter) throw CancellationException()
        }
        while (remaining.isNotEmpty()) {
            currentCoroutineContext().ensureActive(); active()
            if (prefetchPaused()) return
            // Reprioritize after a seek; once the later pages are cached, fill earlier gaps.
            val ordinal = state.value.pages[state.value.index].ordinal
            val page = remaining.firstOrNull { it.ordinal >= ordinal } ?: remaining.first()
            try {
                // Every repository fetches/caches the encoded image before reading its bounds.
                withContext(ContentPriorityContext(ContentPriority.CHAPTER)) { preparePage(page) }
                currentCoroutineContext().ensureActive(); active()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                prefetchFailed(failure)
                if (prefetchPaused()) return
                // A speculative failure must not block other pages. The page's existing
                // foreground loader reports the actual error and offers image retry.
            }
            remaining.remove(page)
            yield()
        }
    }
    private fun stopPrefetch() {
        nextTicket++
        nextJob?.cancel()
        nextJob = null
        nextPriority = null
        nextAttempt = null
        mutable.value = state.value.copy(chapterBusy = state.value.chapterBusy && !resolvingNextDirectory,
            nextBusy = false, nextRequested = false, nextError = null)
        resolvingNextDirectory = false
    }

    fun configurePreload(view: ReaderImageViewport, nearby: Boolean, continuous: Boolean) {
        if (viewport != view || nearbyOnly != nearby || continuousReading != continuous) {
            val requested = state.value.nextRequested && continuous
            stopPrefetch()
            if (requested) mutable.value = state.value.copy(nextRequested = true)
            viewport = view
            nearbyOnly = nearby
            continuousReading = continuous
        }
        prefetchNext(continuous)
    }

    fun stripBuffered(chapter: String) {
        if (chapter != bufferedChapter && state.value.pages.getOrNull(state.value.index)?.chapterId == chapter) {
            bufferedChapter = chapter
            prefetchNext(continuousReading)
        }
    }

    private suspend fun prepareDisplayPage(page: SourcePageResource, view: ReaderImageViewport, index: Int, count: Int,
        fraction: Float = 0f): SourcePageResource {
        val sized = if (view.strip) preparePage(page) else page
        image(sized, displayKey(sized, view, index, count, fraction))
        return sized
    }

    private fun displayKey(page: SourcePageResource, view: ReaderImageViewport, index: Int, count: Int, fraction: Float = 0f): ReaderBitmapKey {
        val top = if (view.strip) onlineTileTop(page, fraction) else 0
        val bottom = if (view.strip) minOf(requireNotNull(page.height).toLong(), top.toLong() + onlineTileStep(requireNotNull(page.width).toInt())).toInt() else null
        return ReaderBitmapKey(page.chapterId, page.id, pagedImageWidth(view.width, index, count, view.spread), top, bottom)
    }

    private fun displayedSpreadTail(current: OnlineReaderState): SourcePageResource? {
        if (!continuousReading || viewport?.spread != true || current.pages.isEmpty()) return null
        val last = current.pages.last()
        if (current.index / 2 != current.pages.lastIndex / 2 || last.chapterId == current.pages[current.index].chapterId) return null
        val key = "${pageIdentity(last)}:0"
        return last.takeIf { key == endViewportKey && key in loadedTiles }
    }

    /** Only the immediate successor can be appended. Its first drawable region releases the boundary. */
    fun prefetchNext(continuous: Boolean, retry: Boolean = false) {
        val view = viewport ?: return
        val generation = activeEpoch() ?: return
        if (retry) retryStorage()
        val current = state.value
        if (current.loading || current.pages.isEmpty() || view.width <= 0) return
        val anchorChapter = current.pages[current.index].chapterId
        // A one-page successor can fit beside the anchor. Prepare from that chapter
        // once its last page is on screen, without changing the selected page or progress.
        val chapter = if (continuous) displayedSpreadTail(current)?.chapterId ?: anchorChapter else anchorChapter
        val end = current.pages.indexOfLast { it.chapterId == chapter }
        if (end < current.pages.lastIndex) {
            if (continuous) return
            mutable.value = current.copy(pages = current.pages.take(end + 1), atSeriesEnd = terminalChapter == chapter)
        }
        val remaining = end - current.index
        val requested = state.value.nextRequested
        val ready = displayedChapter == anchorChapter && (!view.strip || bufferedChapter == chapter)
        if (!requested) {
            if (continuous && !retry && displayedChapter != anchorChapter) return
            if (nearbyOnly && remaining > 1) return
            if (remaining > 3 && (!continuous || !ready)) return
            if (prefetchPaused() && !retry) return
        }
        if (nextJob?.isActive == true) {
            if (requested || remaining <= 3) nextPriority?.let { ContentRequests.promote(it, if (requested) ContentPriority.READER else ContentPriority.NEIGHBOR) }
            return
        }
        if (current.chapterBusy) return
        if (terminalChapter == chapter) {
            if (!state.value.atSeriesEnd || requested) mutable.value = state.value.copy(atSeriesEnd = true, nextRequested = false)
            recordBookEnd()
            return
        }
        if (!retry && nextAttempt == chapter) return
        nextAttempt = chapter
        val ticket = ++nextTicket
        val priority = ContentPriorityContext(if (requested) ContentPriority.READER else if (remaining <= 3) ContentPriority.NEIGHBOR else ContentPriority.CHAPTER)
        nextPriority = priority
        mutable.value = state.value.copy(nextBusy = true, nextError = null)
        nextJob = viewModelScope.launch(priority) {
            try {
                val caller = currentCoroutineContext()
                fun active() {
                    caller.ensureActive(); repository.active()
                    if (ticket != nextTicket || activeEpoch() != generation) throw CancellationException()
                }
                val directory = if (offlineOnly) ReaderDirectory(repository.completeOfflineCatalog(), SourceContinuation.End)
                    else ReaderDirectory(state.value.chapters, state.value.chapterNext)
                val target = adjacentReaderChapter(mangaKey, chapter, 1, directory, fetch = { request ->
                    resolvingNextDirectory = true
                    mutable.value = state.value.copy(chapterBusy = true, chapterError = null)
                    try { repository.chapters(request) }
                    finally {
                        if (ticket == nextTicket) {
                            resolvingNextDirectory = false
                            mutable.value = state.value.copy(chapterBusy = false)
                        }
                    }
                },
                    publish = { active(); mutable.value = state.value.copy(chapters = it.chapters, chapterNext = it.next) }, active = ::active)
                if (target == null) {
                    terminalChapter = chapter
                    if (state.value.nextRequested) retryDirection = null
                    mutable.value = state.value.copy(atSeriesEnd = true, nextRequested = false)
                    recordBookEnd()
                    return@launch
                }
                if (!continuous) return@launch
                if (offlineOnly && target.id !in repository.offlineIds()) throw IOException("下一话尚未下载，可从目录选择已下载章节")
                val pages = repository.pages(target.id)
                active()
                require(pages.isNotEmpty() && pages.all { it.manga == mangaKey && it.chapterId == target.id }) { "下一话正文为空或身份不匹配" }
                val entry = state.value.pages.size
                val first = prepareDisplayPage(pages.first(), view, entry, entry + pages.size)
                active()
                val jump = state.value.nextRequested && state.value.pages[state.value.index].chapterId == chapter
                val prepared = pages.toMutableList().also { it[0] = first }
                mutable.value = state.value.copy(pages = state.value.pages + prepared, nextRequested = false, nextError = null)
                if (jump) { retryDirection = null; position(entry) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (ticket == nextTicket && repository.isActive()) {
                    prefetchFailed(error)
                    mutable.value = state.value.copy(nextError = readerError(error))
                }
            } finally {
                if (ticket == nextTicket) mutable.value = state.value.copy(nextBusy = false)
            }
        }
    }

    /** Once the boundary is usable, warm two screens and fill the remaining encoded pages on disk. */
    suspend fun warmNextChapter(chapter: String, view: ReaderImageViewport) {
        val generation = activeEpoch() ?: return
        val pages = state.value.pages
        val start = pages.indexOfFirst { it.chapterId == chapter }
        if (start < 0) return
        var remainingHeight = view.height.toLong() * 2
        for (index in start until pages.size) {
            val page = pages[index]
            if (page.chapterId != chapter) break
            currentCoroutineContext().ensureActive()
            if (activeEpoch() != generation || nearbyOnly || prefetchPaused()) return
            try {
                if (remainingHeight > 0) {
                    withContext(ContentPriorityContext(ContentPriority.NEIGHBOR)) {
                        if (view.strip) {
                            val sized = preparePage(page)
                            for (tile in onlineTiles(listOf(sized))) {
                                if (remainingHeight <= 0) break
                                image(sized, tile.bitmapKey(view.width))
                                remainingHeight -= requireNotNull(tile.displayHeight(view.width))
                            }
                        } else {
                            image(page, displayKey(page, view, index, pages.size))
                            if (!view.spread || index % 2 == 1 || index == pages.lastIndex) remainingHeight -= view.height
                        }
                    }
                } else {
                    if (offlineOnly) return
                    // Far-ahead sizes can be applied together without relaying out the current strip per file.
                    withContext(ContentPriorityContext(ContentPriority.PRELOAD)) { preparePage(page, publishSize = false) }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                prefetchFailed(error)
                if (prefetchPaused()) return
                // Keep later pages speculative; the failed page retains its visible retry.
                remainingHeight = 0
            }
            yield()
        }
        currentCoroutineContext().ensureActive()
        if (activeEpoch() != generation) return
        val current = state.value
        val sized = current.pages.map { page ->
            val size = if (page.chapterId == chapter) encodedSizes[chapter to page.id] else null
            if (size == null || (page.width == size.first.toUInt() && page.height == size.second.toUInt())) page
            else page.copy(width = size.first.toUInt(), height = size.second.toUInt())
        }
        if (sized != current.pages) mutable.value = current.copy(pages = sized)
    }

    fun retry() {
        val target = retryChapter
        if (target != null) chapter(target, retryAtEnd, retryResume)
        else retryDirection?.let(::adjacent) ?: load()
    }

    fun load() {
        if (state.value.loading || loaded) return
        mutable.value = state.value.copy(loading = true, error = null)
        loadJob = viewModelScope.launch {
            try {
                val progress = repository.progress()
                val chapter = savedState.get<String>("chapter") ?: requestedChapter ?: progress?.chapterId
                    ?: if (syntheticPrivate) "chapter-1" else throw IOException("尚无在线阅读进度，请返回详情选择章节")
                val pages = repository.pages(chapter)
                ensureActive(); repository.active()
                val chapterProgress = repository.chapterProgress(chapter)
                ensureActive(); repository.active()
                val anchor = if (chapterProgress != null) chapterReadingAnchor(pages, chapterProgress) else onlineReadingAnchor(pages, progress)
                val index = anchor.first
                val explicit = progress?.modeExplicit ?: false
                val default = if (syntheticPrivate || (explicit && decodeReadingMode(progress?.mode) != null)) ReadingMode.LTR else data.readingDefault(identity.world)
                repository.active()
                val mode = resolveReadingMode(progress?.mode, explicit, default)
                mutable.value = OnlineReaderState(pages, index, mode, modeExplicit = explicit, fraction = anchor.second, offlineIds = if(offlineOnly) repository.offlineIds() else emptySet())
                savedState["chapter"] = chapter
                loaded = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                mutable.value = state.value.copy(loading = false,
                    error = if (error is IOException) error.message else failure(error))
            }
        }
    }
    fun cancel() {
        loadJob?.cancel()
        if (state.value.nextRequested) stopPrefetch()
        mutable.value = state.value.copy(loading = false, nextRequested = false, nextBusy = false, error = "加载已取消，可重试")
    }
    fun position(index: Int) {
        if (state.value.loading || index !in state.value.pages.indices) return
        if (!repository.isActive()) return
        val sameDisplayedPage = index == state.value.index && visibleLoaded == pageIdentity(state.value.pages[index])
        if (state.value.pages.getOrNull(state.value.index)?.chapterId != state.value.pages[index].chapterId) flush()
        mutable.value = state.value.copy(index = index, fraction = 0f, jumpRevision = state.value.jumpRevision + 1,
            boundaryMessage = null, nextRequested = false)
        if (sameDisplayedPage) record() else visibleLoaded = null
    }
    fun settledPage(index: Int, mode: ReadingMode) {
        if (state.value.mode == mode && index != state.value.index) position(index)
    }
    fun mode(mode: ReadingMode) {
        if (!repository.isActive()) return
        if (state.value.mode == mode && state.value.modeExplicit) return
        val changed = state.value.mode != mode
        // An explicit choice can update already displayed progress without moving its anchor.
        mutable.value = state.value.copy(mode = mode, modeExplicit = true)
        if (visibleLoaded == state.value.pages.getOrNull(state.value.index)?.let(::pageIdentity) && visibleLoaded != null) record()
        if (changed) {
            loadedTiles.clear()
            visibleLoaded = null
            bufferedChapter = null
            displayedChapter = null
        }
    }
    // Do not move durable progress to an image that failed to load or was only prefetched.
    fun displayed(pageId: String, top: Int = 0, chapterId: String? = state.value.pages.getOrNull(state.value.index)?.chapterId) {
        if (privateContent && !session.state.value.foreground) return
        if (state.value.loading || !repository.isActive()) return
        val key = "$chapterId:$pageId"
        loadedTiles.add("$key:$top")
        val page = state.value.pages.getOrNull(state.value.index)
        if (page != null && pageIdentity(page) == key &&
            (state.value.mode != ReadingMode.STRIP || onlineTileTop(page, state.value.fraction) == top)) {
            recordDisplayed(page)
        } else if (displayedSpreadTail(state.value)?.let(::pageIdentity) == key) {
            prefetchNext(continuousReading)
        }
        recordBookEnd()
    }
    fun unloaded(pageId: String, top: Int, chapterId: String? = state.value.pages.getOrNull(state.value.index)?.chapterId) {
        loadedTiles.remove("$chapterId:$pageId:$top")
    }
    fun stripPosition(index: Int, fraction: Float, top: Int) {
        if (privateContent && !session.state.value.foreground) return
        if (state.value.loading || !repository.isActive() || state.value.mode != ReadingMode.STRIP || index !in state.value.pages.indices) return
        if (state.value.pages[state.value.index].chapterId != state.value.pages[index].chapterId) flush()
        mutable.value = state.value.copy(index = index, fraction = fraction.coerceIn(0f, .9999f))
        val page = state.value.pages[index]
        if ("${pageIdentity(page)}:$top" in loadedTiles) recordDisplayed(page) else visibleLoaded = null
    }
    private fun recordDisplayed(page: SourcePageResource) {
        visibleLoaded = pageIdentity(page)
        record()
        if (displayedChapter != page.chapterId) {
            displayedChapter = page.chapterId
            prefetchNext(continuousReading)
        }
    }
    fun dimensions(page: SourcePageResource, size: Pair<Int, Int>) {
        val index = state.value.pages.indexOfFirst { it.id == page.id && it.chapterId == page.chapterId }
        if (index < 0 || !repository.isActive()) return
        val current = state.value.pages[index]
        if (current.width == size.first.toUInt() && current.height == size.second.toUInt()) return
        mutable.value = state.value.copy(pages = state.value.pages.toMutableList().also {
            it[index] = current.copy(width = size.first.toUInt(), height = size.second.toUInt())
        })
    }
    private fun record() {
        if (!repository.isActive()) return
        val next = ProgressWrite(state.value.pages[state.value.index], state.value.mode,
            state.value.fraction, state.value.modeExplicit)
        savedState["chapter"] = next.page.chapterId
        if (pending == next) return
        pending = next; revision++
        pendingChapters.remove(next.page.chapterId)
        pendingChapters[next.page.chapterId] = revision to next
        mutable.value = state.value.copy(saved = false, saveError = null)
        saveDelay?.cancel()
        saveDelay = viewModelScope.launch { if (next.mode == ReadingMode.STRIP) delay(250); flush().join() }
    }
    fun flush(): Job {
        return writer.launch {
            writeLock.withLock {
                try {
                    // Keep the last unsaved anchor of each visited chapter, including after a write failure.
                    for ((chapter, entry) in pendingChapters.toMap()) {
                        val (version, snapshot) = entry
                        repository.save(snapshot.page, snapshot.mode, snapshot.fraction, snapshot.explicit)
                        if (pendingChapters[chapter]?.first == version) pendingChapters.remove(chapter)
                    }
                    pendingEnd?.let { end ->
                        bookInformation.markReadToEnd(sourceId, mangaKey.mangaId, end.chapterId)
                        savedEnd = pageIdentity(end)
                        if (pendingEnd == end) pendingEnd = null
                    }
                    mutable.value = state.value.copy(saved = pendingChapters.isEmpty() && pendingEnd == null, saveError = null)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { mutable.value = state.value.copy(saveError = "阅读进度未保存，请重试") }
            }
        }
    }
    fun moreChapters() {
        if (state.value.chapterBusy || state.value.loading || !repository.isActive()) return
        val request = (state.value.chapterNext as? SourceContinuation.Next)?.request ?: return
        mutable.value = state.value.copy(chapterBusy = true, chapterError = null)
        chapterJob = viewModelScope.launch {
            try {
                val result = repository.chapters(request)
                ensureActive(); repository.active()
                mutable.value = state.value.copy(chapters = (state.value.chapters + result.items).distinctBy { it.id },
                    chapterNext = result.continuation, chapterBusy = false)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutable.value = state.value.copy(chapterBusy = false, chapterError = failure(error)) }
        }
    }
    fun advance(direction: Int, continuous: Boolean) {
        if (state.value.loading || state.value.pages.isEmpty()) return
        val next = state.value.index + direction
        if (next in state.value.pages.indices) position(next)
        else if (continuous) { if (direction > 0) prefetchNext(true, retry = true) else adjacent(direction) }
        else mutable.value = state.value.copy(boundaryMessage = "已到章节边界，可从目录选择或开启连读")
    }
    fun adjacent(direction: Int) {
        if (state.value.loading || state.value.pages.isEmpty() || !repository.isActive()) return
        chapterJob?.cancel()
        if (!resolvingNextDirectory && state.value.chapterBusy) mutable.value = state.value.copy(chapterBusy = false)
        retryDirection = direction; retryChapter = null
        val current = state.value.pages[state.value.index].chapterId
        val currentStart = state.value.pages.indexOfFirst { it.chapterId == current }
        val currentEnd = state.value.pages.indexOfLast { it.chapterId == current }
        val buffered = if (direction > 0) currentEnd + 1 else currentStart - 1
        if (buffered in state.value.pages.indices) {
            val page = state.value.pages[buffered]
            val view = viewport
            if (direction < 0 || view == null || ((!view.strip || (page.width != null && page.height != null)) &&
                    cachedBitmap(displayKey(page, view, buffered, state.value.pages.size)) != null)) {
                retryDirection = null
                position(buffered)
            } else {
                // The chapter was appended earlier but its first bitmap may have been evicted.
                stopPrefetch()
                val ticket = nextTicket
                mutable.value = state.value.copy(loading = true, nextBusy = true, nextRequested = true, chapterBusy = false, error = null)
                loadJob = viewModelScope.launch {
                    try {
                        prepareDisplayPage(page, view, buffered, state.value.pages.size)
                        ensureActive(); repository.active()
                        mutable.value = state.value.copy(loading = false)
                        retryDirection = null
                        position(buffered)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) { if (ticket == nextTicket) mutable.value = state.value.copy(error = readerError(error)) }
                    finally { if (ticket == nextTicket) mutable.value = state.value.copy(loading = false, nextBusy = false, nextRequested = false) }
                }
            }
            return
        }
        if (direction > 0 && continuousReading && viewport != null) {
            mutable.value = state.value.copy(chapterBusy = resolvingNextDirectory, nextRequested = true, error = null)
            prefetchNext(true, retry = true)
            return
        }
        stopPrefetch()
        mutable.value = state.value.copy(loading = true, chapterBusy = false, error = null, boundaryMessage = null)
        loadJob = viewModelScope.launch {
            try {
                val context = currentCoroutineContext()
                val directory = if (offlineOnly) ReaderDirectory(repository.completeOfflineCatalog(), SourceContinuation.End)
                    else ReaderDirectory(state.value.chapters, state.value.chapterNext)
                val target = adjacentReaderChapter(mangaKey, current, direction, directory, repository::chapters,
                    publish = { mutable.value = state.value.copy(chapters = it.chapters, chapterNext = it.next, chapterError = null) },
                    active = { context.ensureActive(); repository.active() })
                if (target == null) {
                    retryDirection = null
                    if (direction > 0) terminalChapter = current
                    mutable.value = state.value.copy(loading = false, atSeriesEnd = direction > 0 || state.value.atSeriesEnd,
                        boundaryMessage = if (direction > 0) null else "已到第一章")
                    recordBookEnd()
                } else {
                    if (offlineOnly && target.id !in repository.offlineIds()) throw IOException("相邻章节尚未下载。")
                    retryChapter = target.id; retryAtEnd = direction < 0; retryResume = false
                    changeChapter(target.id, retryAtEnd, resume = false)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutable.value = state.value.copy(loading = false, error = readerError(error)) }
        }
    }
    fun chapter(id: String, atEnd: Boolean = false, resume: Boolean = true) {
        if (state.value.loading || state.value.pages.getOrNull(state.value.index)?.chapterId == id || !repository.isActive()) return
        stopPrefetch()
        chapterJob?.cancel()
        mutable.value = state.value.copy(loading = true, chapterBusy = false, error = null, boundaryMessage = null)
        retryChapter = id; retryAtEnd = atEnd; retryResume = resume; retryDirection = null
        loadJob = viewModelScope.launch {
            try { changeChapter(id, atEnd, resume) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutable.value = state.value.copy(loading = false, error = readerError(error)) }
        }
    }
    private fun readerError(error: Exception) = if (error is IOException || error is IllegalArgumentException || error is IllegalStateException)
        error.message ?: "章节切换失败，请重试" else failure(error)
    private suspend fun changeChapter(id: String, atEnd: Boolean, resume: Boolean) {
        val savedChapter = if (resume) repository.chapterProgress(id) else null
        val context = currentCoroutineContext()
        val pages = prepareReaderChapter(mangaKey, id,
            save = { flush().join(); state.value.saveError == null },
            fetch = {
                if (offlineOnly) repository.pages(id)
                else state.value.pages.filter { it.chapterId == id }.ifEmpty { repository.pages(id) }
            },
            release = repository::clearImages, active = { context.ensureActive(); repository.active() })
        if (pages == null) { mutable.value = state.value.copy(loading = false); return }
        val anchor = chapterEntryAnchor(pages, savedChapter, resume, atEnd, state.value.mode)
        val landing = viewport?.let { prepareDisplayPage(pages[anchor.first], it, anchor.first, pages.size, anchor.second) }
        context.ensureActive(); repository.active()
        loadedTiles.clear(); visibleLoaded = null
        savedState["chapter"] = id
        retryChapter = null; retryDirection = null
        val prepared = if (landing == null || landing == pages[anchor.first]) pages else pages.toMutableList().also { it[anchor.first] = landing }
        mutable.value = state.value.copy(pages = prepared, index = anchor.first,
            fraction = anchor.second, loading = false, error = null,
            boundaryMessage = null, nextError = null, atSeriesEnd = false, jumpRevision = state.value.jumpRevision + 1)
    }
    fun background() {
        val switching = state.value.loading && state.value.pages.isNotEmpty()
        stopPrefetch()
        images.clear()
        sizing.clear()
        displayedChapter = null
        bufferedChapter = null
        if (privateContent || switching) { loadJob?.cancel(); chapterJob?.cancel(); mutable.value = state.value.copy(loading = false, chapterBusy = false) }
        loadedTiles.clear(); visibleLoaded = null; flush(); writer.launch { repository.clearImages() }
    }
    fun leave() { loadJob?.cancel(); chapterJob?.cancel(); mutable.value = state.value.copy(loading = false, chapterBusy = false); background() }
    override fun onCleared() {
        images.clear()
        sizing.clear()
        saveDelay?.cancel()
        flush().invokeOnCompletion { writer.launch { try { repository.releaseImages() } finally { try { previewFiles.close() } finally { repository.close(); writer.cancel() } } } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OnlineReaderPage(session: WorldSession, sourceId: String, mangaId: String,
    chapterId: String?, back: () -> Unit, offlineOnly: Boolean = false, syntheticPrivate: Boolean = false,
    finished: () -> Unit = back) {
    val app = LocalContext.current.applicationContext as Application
    val model: OnlineReaderModel = viewModel(key = if (syntheticPrivate) "private-synthetic-reader" else null, factory = viewModelFactory {
        initializer { OnlineReaderModel(app, session, sourceId, mangaId, chapterId, createSavedStateHandle(), offlineOnly, syntheticPrivate) }
    })
    val state by model.state.collectAsStateWithLifecycle()
    val readings = if (syntheticPrivate) null else rememberChapterReadings(session, sourceId, mangaId)
    val readingState = readings?.state?.collectAsStateWithLifecycle()?.value ?: ChapterReadingState()
    val scope = rememberCoroutineScope()
    var sampleOptions by remember { mutableStateOf(ReaderOptions()) }
    val (options, changeOptions) = if (syntheticPrivate) sampleOptions to { next: ReaderOptions -> sampleOptions = next }
        else rememberReaderOptions(session.identity.value.world)
    var leaving by remember { mutableStateOf(false) }
    var tool by rememberSaveable { mutableStateOf<ReaderTool?>(null) }
    var chaptersOpen by rememberSaveable { mutableStateOf(false) }
    // Admission fixtures remain isolated and do not become product statistics.
    val statistics = if (syntheticPrivate) null else rememberReadingTime(session, "online", sourceId, mangaId,
        !state.loading && state.error == null && state.pages.isNotEmpty() && tool == null && !chaptersOpen && !leaving)
    val leave: () -> Unit = {
        if (!leaving) {
            leaving = true
            scope.launch { model.flush().join(); if (model.state.value.saveError == null) back(); leaving = false }
        }
    }
    BackHandler(onBack = leave)
    val finish: () -> Unit = {
        if (!leaving) {
            leaving = true
            scope.launch { model.flush().join(); if (model.state.value.saveError == null) finished(); leaving = false }
        }
    }
    val owner = LocalLifecycleOwner.current
    val sessionState by session.state.collectAsState()
    LaunchedEffect(model, sessionState.foreground) {
        if (model.privateContent) { if (sessionState.foreground) model.load() else model.background() }
    }
    DisposableEffect(owner, model) {
        model.load()
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) {
            tool = null; chaptersOpen = false; model.background()
        } }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); model.leave() }
    }
    var tools by remember { mutableStateOf(false) }
    val chrome = state.pages.isNotEmpty() && (tools || state.error != null)
    var bookTitle by remember(model, sessionState.visibilityEpoch) { mutableStateOf<String?>(null) }
    LaunchedEffect(chrome, model, sessionState.visibilityEpoch) {
        if (chrome && sessionState.foreground && bookTitle == null) bookTitle = model.cachedBookTitle()
    }
    ReaderImmersive(chrome || tool != null || chaptersOpen)
    LaunchedEffect(state.saveError) { if (state.saveError != null) tools = true }
    ToastEffect(state.boundaryMessage, NoticeTone.INFO)
    ToastEffect(state.cacheNotice, NoticeTone.ERROR,
        actionLabel = if (state.storagePaused) "重试预加载" else null,
        onAction = if (state.storagePaused) model::retryStorage else null)
    val currentChapter = state.pages.getOrNull(state.index)?.chapterId.orEmpty()
    val chapterStart = remember(state.pages, currentChapter) { state.pages.indexOfFirst { it.chapterId == currentChapter }.coerceAtLeast(0) }
    val chapterCount = remember(state.pages, currentChapter) { state.pages.count { it.chapterId == currentChapter } }
    val nextChapter = state.pages.getOrNull(chapterStart + chapterCount)?.chapterId
    val nearbyOnly = !offlineOnly && (model.gallery || (options.wifiChapter && !readerWifiAvailable(options.wifiChapter)))
    LaunchedEffect(model, owner, currentChapter, state.loading, sessionState.foreground, nearbyOnly, state.storagePaused, if (nearbyOnly) state.index else -1) {
        if (!state.loading && sessionState.foreground && !state.storagePaused) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.prefetchCurrentChapter(nearbyOnly) }
        }
    }
    val openChapters: () -> Unit = {
        chaptersOpen = true; readings?.refresh(); if (state.chapters.isEmpty()) model.moreChapters()
    }
    CompositionLocalProvider(LocalReadingTime provides statistics,
        LocalReaderTap provides { tools = !tools }, LocalReaderChromeVisible provides chrome) {
        Box(Modifier.fillMaxSize().background(ReaderBackground).testTag(if (syntheticPrivate) "private-synthetic-reader" else if (isBaoziSource(sourceId)) "baozi-reader" else if (isCopySource(sourceId)) "copy-reader" else "komga-reader")) {
            if (state.pages.isEmpty()) ReaderLoadingScreen(state.error ?: state.saveError,
                state.loading || (state.error == null && state.saveError == null), leave, model::retry, model::cancel)
            if (state.pages.isNotEmpty()) ReaderCanvas(Modifier.fillMaxSize().background(WorldColors.DarkBackground)) {
                val width = with(LocalDensity.current) { maxWidth.roundToPx() }
                val height = with(LocalDensity.current) { maxHeight.roundToPx() }
                val spread = readerSpreadEnabled(options.spread, state.mode, maxWidth.value, maxHeight.value)
                val view = ReaderImageViewport(width, height, state.mode == ReadingMode.STRIP, spread)
                val lifecycle by owner.lifecycle.currentStateFlow.collectAsState()
                val active = sessionState.foreground && lifecycle.isAtLeast(Lifecycle.State.STARTED) && !state.loading && !leaving
                LaunchedEffect(model, view, active, state.index, nextChapter, state.chapterBusy, options.continuous, nearbyOnly, state.storagePaused) {
                    if (active) model.configurePreload(view, nearbyOnly, options.continuous)
                }
                LaunchedEffect(model, view, active, nextChapter, options.continuous, nearbyOnly, state.storagePaused) {
                    if (active && options.continuous && !nearbyOnly && !state.storagePaused && nextChapter != null) model.warmNextChapter(nextChapter, view)
                }
                key(state.pages.first().chapterId, state.mode) {
                    if (state.mode == ReadingMode.STRIP) key(state.jumpRevision) {
                        OnlineStrip(model, state, width, options, nearbyOnly, !chrome && tool == null && !chaptersOpen && !leaving, finish)
                    } else OnlinePagedReader(model, state, width, options, !chrome && tool == null && !chaptersOpen && !leaving,
                        spread, nearbyOnly, sessionState.visibilityEpoch.takeIf { active && !state.storagePaused }, finish)
                }
            }
            val showNextStatus = state.nextRequested || (state.mode != ReadingMode.STRIP && state.pages.isNotEmpty() &&
                state.index >= state.pages.lastIndex - 1 && (state.nextError != null || state.nextBusy))
            if (showNextStatus || (chrome && state.saveError != null)) ReaderBottomNotices(chrome) {
                if (showNextStatus) {
                    NextChapterStatus(state.nextError, options.continuous) { model.prefetchNext(options.continuous, retry = true) }
                }
                if (chrome && state.saveError != null) {
                    ReaderSaveFeedback(state.saved, state.saveError, { model.flush() }, "online-reader-save", forceBack = back)
                }
            }
            if (chrome) Column(Modifier.align(Alignment.TopCenter).referenceToolEntrance(fromTop = true)) {
                val chapter = remember(state.chapters, currentChapter) {
                    val index = state.chapters.indexOfFirst { it.id == currentChapter }
                    state.chapters.getOrNull(index)?.let { chapterTitle(it.title, it.ordinal.toInt().takeIf { n -> n > 0 } ?: (index + 1)) }
                }
                ReaderTopBar(bookTitle ?: chapter ?: if (offlineOnly) "离线阅读" else "在线阅读",
                    state.mode, !state.loading && !leaving && state.pages.isNotEmpty(), leaving, leave, chapters = openChapters,
                    chapter = chapter?.takeIf { bookTitle != null && it != bookTitle })
                val statisticsError = statistics?.error?.collectAsState()?.value == true
                if (syntheticPrivate || state.loading || state.error != null || state.storagePaused ||
                    (readings != null && readingState.error != null) || statisticsError) {
                    ReaderStatusPill(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp)) {
                        Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            if (statisticsError) ReadingTimeFeedback(statistics)
                            if (syntheticPrivate) Text("合成图片验证 · 独立测试进度 · 不连接图源")
                            if (state.loading) {
                                RequestLoading()
                                TextButton(onClick = model::cancel) { Text("取消加载") }
                            }
                            state.error?.let { message ->
                                RequestFeedback(message, Modifier.padding(16.dp))
                                TextButton(feedbackAttempt(model::retry)) { Text("重试") }
                            }
                            if (state.storagePaused) {
                                Text("存储空间不足，已暂停预加载")
                                TextButton(onClick = model::retryStorage) { Text("重试预加载") }
                            }
                            if (readings != null && readingState.error != null) ChapterReadingStatus(readingState, readings::refresh)
                        }
                    }
                }
            }
            if (chrome) Box(Modifier.align(Alignment.BottomCenter).referenceToolEntrance()) {
                ReaderSeekBar(currentChapter, state.index - chapterStart, chapterCount, !state.loading && !leaving, { model.position(chapterStart + it) },
                    previous = { model.advance(-1, options.continuous) }, next = { model.advance(1, options.continuous) },
                    canPrevious = state.index > 0 || options.continuous, canNext = state.index < state.pages.lastIndex || options.continuous,
                    showPage = { tool = ReaderTool.PAGE }, showTool = { tool = it }, hide = { tools = false })
            }
        }
        if (state.pages.isNotEmpty()) {
            if (chaptersOpen) ReaderChapterDialog(state, offlineOnly, readingState, !state.loading && !leaving,
                dismiss = { chaptersOpen = false }, select = { model.chapter(it) }, more = model::moreChapters,
                restart = { model.position(chapterStart) }, adjacent = model::adjacent, refreshReadings = { readings?.refresh() },
                mark = if (readings == null) null else { completed -> readings.mark(currentChapter, completed) })
            tool?.let { selectedTool ->
                ReaderToolDialog(selectedTool, currentChapter, state.index - chapterStart, chapterCount, state.mode, options,
                    !state.loading && !leaving, online = true, dismiss = { tool = null }, selectMode = model::mode,
                    jumpTo = { model.position(chapterStart + it) }, changeOptions = changeOptions,
                    optionsSummary = if (syntheticPrivate) "合成样本选项仅本次生效，不修改应用偏好。"
                        else "阅读操作按空间即时保存，保留作品的阅读方式与进度。")
            }
        }
    }
}

@Composable
private fun OnlinePagedReader(model: OnlineReaderModel, state: OnlineReaderState, width: Int,
    options: ReaderOptions, keysEnabled: Boolean, spread: Boolean, nearbyOnly: Boolean, preloadEpoch: Long?, finished: () -> Unit) {
    val unit = if (spread) 2 else 1
    val groups = (state.pages.size + unit - 1) / unit
    key(spread) {
        val pager = rememberPagerState(initialPage = state.index / unit) { groups + if (state.atSeriesEnd) 2 else 0 }
        PreloadPagerNeighbors(pager, state.pages, width, spread, preloadEpoch,
            pageKey = { it.chapterId to it.id }, allowed = if (nearbyOnly) (state.index - 2)..(state.index + 2) else null,
            failed = model::prefetchFailed, warm = model::warmPagedPage)
        val onFinished by rememberUpdatedState(finished)
        LaunchedEffect(pager, groups, state.atSeriesEnd) {
            snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { page ->
                if (state.atSeriesEnd && page == groups + 1) onFinished()
            }
        }
        val scope = rememberCoroutineScope()
        var zoomedPages by remember(pager.settledPage) { mutableStateOf(emptySet<Int>()) }
        LaunchedEffect(state.index, state.jumpRevision) {
            if (!pager.isScrollInProgress && pager.settledPage != state.index / unit) pager.scrollToPage(state.index / unit)
        }
        LaunchedEffect(pager, options.continuous) {
            snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { group ->
                if (group * unit < model.state.value.pages.size) model.settledPage(settledReaderAnchor(model.state.value.index, group, spread), state.mode)
            }
        }
        LaunchedEffect(pager, state.pages.lastOrNull()?.let { "${it.chapterId}:${it.id}" }, state.mode) {
            snapshotFlow { pager.settledPage.takeUnless { pager.isScrollInProgress } }.distinctUntilChanged().collect { group ->
                val pages = model.state.value.pages
                val last = pages.lastIndex
                val containsLast = group != null && group * unit <= last && group * unit + unit > last
                model.endPageShown(pages.lastOrNull().takeIf { containsLast })
            }
        }
        ReaderVolumeKeys(options.volume && keysEnabled && zoomedPages.isEmpty() && !state.loading, options.invertVolume) { direction ->
            val target = pager.settledPage + direction
            if (target in 0 until groups) scope.launch { pager.animateScrollToPage(target) }
            else if (target in groups..groups + 1 && state.atSeriesEnd) scope.launch { pager.animateScrollToPage(target) }
            else if (options.continuous) { if (direction > 0) model.prefetchNext(true, retry = true) else model.adjacent(direction) }
        }
        ReadingPager(pager, state.mode, "online-pager", { group -> if (group < groups) "${state.pages[group * unit].chapterId}:${state.pages[group * unit].id}" else "series-end-${group - groups}" },
            enabled = zoomedPages.isEmpty() && !state.loading) { group ->
            if (group >= groups) ReaderSeriesEnd(Modifier.fillMaxSize())
            else Row(Modifier.fillMaxSize()) {
                val visible = pager.isReaderPageVisible(group)
                spreadIndices(group, state.pages.size, spread, state.mode == ReadingMode.RTL).forEach { index ->
                    OnlineReaderImage(model, state.pages[index], pagedImageWidth(width, index, state.pages.size, spread),
                        index == state.index && group == pager.settledPage && !pager.isScrollInProgress,
                        Modifier.weight(1f).fillMaxHeight(), doubleTap = options.doubleTap,
                        gestureActive = group == pager.settledPage && !pager.isScrollInProgress && !state.loading,
                        requestAllowed = visible, spreadWidth = width) {
                            zoomedPages = if (it) zoomedPages + index else zoomedPages - index
                        }
                }
            }
        }
    }
}

@Composable
private fun NextChapterStatus(error: String?, continuous: Boolean, modifier: Modifier = Modifier, retry: () -> Unit) {
    ReaderStatusPill(modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        if (error == null) Text(if (continuous) "正在准备下一话…" else "正在读取目录…")
        else {
            Text(error, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = retry) { Text(if (continuous) "重试下一话" else "重试目录") }
        }
    }
}

@Composable
private fun ReaderSeriesEnd(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().heightIn(min = 320.dp).padding(24.dp), contentAlignment = Alignment.Center) {
        Text("已读到当前目录最后一话\n再翻一页返回详情", color = WorldColors.DarkInk, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun OnlineReaderImage(model: OnlineReaderModel, page: SourcePageResource, width: Int, selected: Boolean,
    modifier: Modifier = Modifier, top: Int = 0, bottom: Int? = null, doubleTap: Boolean = false,
    gestureActive: Boolean = selected, requestAllowed: Boolean = true, spreadWidth: Int? = null, zoomChanged: (Boolean) -> Unit = {}) {
    val owner = LocalLifecycleOwner.current
    val lifecycle by owner.lifecycle.currentStateFlow.collectAsState()
    val visibility by model.session.state.collectAsState()
    val active = lifecycle.isAtLeast(Lifecycle.State.STARTED) && visibility.foreground && model.repository.isActive()
    val epoch = visibility.visibilityEpoch
    val bitmapKey = remember(page.chapterId, page.id, width, top, bottom) {
        ReaderBitmapKey(page.chapterId, page.id, width, top, bottom)
    }
    var bitmap by remember(bitmapKey) { mutableStateOf(model.cachedBitmap(bitmapKey)) }
    var preview by remember(bitmapKey) { mutableStateOf(if (bitmap == null) model.cachedPreview(bitmapKey, spreadWidth) else null) }
    var error by remember(bitmapKey) { mutableStateOf<String?>(null) }
    var attempt by remember(bitmapKey) { mutableIntStateOf(0) }
    var bitmapEpoch by remember(bitmapKey) { mutableLongStateOf(if (bitmap != null || preview != null) epoch else -1) }
    DisposableEffect(bitmapKey) {
        onDispose {
            // Published Bitmap pixels can still be in a render command. Drop UI ownership;
            // do not recycle memory underneath a queued GPU draw or promise zeroization.
            bitmap = null
            preview = null
            model.unloaded(page.id, top, page.chapterId)
        }
    }
    LaunchedEffect(bitmapKey, attempt, active, epoch, requestAllowed) {
        model.unloaded(page.id, top, page.chapterId)
        bitmap = if (active) model.cachedBitmap(bitmapKey) else null
        preview = if (active && bitmap == null) model.cachedPreview(bitmapKey, spreadWidth) else null
        if (bitmap != null || preview != null) bitmapEpoch = epoch
        error = null
        if (active && requestAllowed) try {
            if (bitmap == null && preview == null) launch {
                val cached = try { model.preview(bitmapKey) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { null }
                if (bitmap == null && cached != null) { bitmapEpoch = epoch; preview = cached }
            }
            val result = bitmap ?: model.image(page, bitmapKey)
            bitmapEpoch = epoch; bitmap = result; preview = null
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            model.prefetchFailed(failure)
            error = if (failure is IOException) failure.message else model.failure(failure)
        }
    }
    val changing by remember(model) { model.state.map { it.loading }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = remember(model) { model.state.value.loading })
    LaunchedEffect(bitmap, selected, gestureActive, changing, active, epoch) {
        if (active && !changing && bitmap != null && bitmapEpoch == epoch && (selected || gestureActive)) model.displayed(page.id, top, page.chapterId)
    }
    ReadingImageVisibility(selected && active && !changing && bitmap != null && bitmapEpoch == epoch)
    Box(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        val pixels = (bitmap ?: preview)?.takeIf { active && bitmapEpoch == epoch }
        if (pixels != null) {
            @Composable fun Pixels() {
                Image(pixels.asImageBitmap(), "第 ${page.ordinal} 页${if (bottom != null) "，分段 ${top + 1} 至 $bottom" else ""}",
                    contentScale = if (bottom == null) ContentScale.Fit else ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
            }
            if (bottom == null) ReaderZoomBox("${page.chapterId}:${page.id}", doubleTap, Modifier.fillMaxSize(), gestureActive,
                pixels.width, pixels.height, changed = zoomChanged) { Pixels() } else Pixels()
        } else if (error == null) CircularProgressIndicator()
        if (error != null) Surface(color = MaterialTheme.colorScheme.surface) { Column(horizontalAlignment = Alignment.CenterHorizontally) {
            RequestFeedback(error!!, persistent = true)
            ReferenceButton(onClick = { attempt++ }) { Text("重试图片") }
        } }
    }
}

@Composable
private fun OnlineStrip(model: OnlineReaderModel, state: OnlineReaderState, width: Int, options: ReaderOptions, nearbyOnly: Boolean, keysEnabled: Boolean, finished: () -> Unit) {
    val tiles = remember(state.pages) { onlineTiles(state.pages) }
    val initial = remember(width) { state.index to state.fraction }
    val list = remember(width) { LazyListState(tiles.indexOfFirst { it.index == initial.first }.coerceAtLeast(0)) }
    var restored by remember(width) { mutableStateOf(false) }
    val target = state.pages[initial.first.coerceIn(state.pages.indices)]
    LaunchedEffect(width, target.width, target.height) {
        if (!restored && target.width != null && target.height != null) {
            val top = onlineTileTop(target, initial.second)
            val index = tiles.indexOfFirst { it.index == initial.first && it.top == top }.coerceAtLeast(0)
            val offset = ((initial.second * target.height!!.toInt() - top).coerceAtLeast(0f) * width / target.width!!.toInt()).toInt()
            list.scrollToItem(index, offset)
            restored = true
        }
    }
    val currentTiles by rememberUpdatedState(tiles)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val visibility by model.session.state.collectAsState()
    val predecodeActive = lifecycle.isAtLeast(Lifecycle.State.STARTED) && visibility.foreground && !state.loading
    val pageRange = if (nearbyOnly) (state.index - 2)..(state.index + 2) else null
    PreloadStripWindow(list, tiles, width, predecodeActive && !state.storagePaused, pageRange,
        keyOf = { it.key }, pageIndex = { it.index }, heightOf = { it.displayHeight(width) },
        buffered = { model.stripBuffered(it.page.chapterId) }, failed = model::prefetchFailed) { tile, previewOnly ->
        withContext(ContentPriorityContext(ContentPriority.NEIGHBOR)) { model.warmTile(tile, width, previewOnly) }
    }
    LaunchedEffect(list, restored) {
        if (restored) snapshotFlow {
            val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }
            // Preloading dimensions can insert tiles above the viewport before layout catches up.
            val tile = currentTiles.firstOrNull { it.key == item?.key }
            if (item == null || tile?.bottom == null) null else {
                val fraction = (tile.top + list.firstVisibleItemScrollOffset.toFloat() / item.size.coerceAtLeast(1) * (tile.bottom - tile.top)) / tile.page.height!!.toInt()
                Triple(tile.index, fraction.coerceIn(0f, .9999f), tile.top)
            }
        }.distinctUntilChanged().collect { it?.let { (index, fraction, top) -> model.stripPosition(index, fraction, top) } }
    }
    LaunchedEffect(list, restored, predecodeActive, tiles.lastOrNull()) {
        if (restored && predecodeActive) snapshotFlow {
            val last = currentTiles.lastOrNull()
            val visible = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == last?.key }
            if (last?.bottom != null && visible != null &&
                visible.offset + visible.size <= list.layoutInfo.viewportEndOffset &&
                visible.offset + visible.size > list.layoutInfo.viewportStartOffset) last else null
        }.distinctUntilChanged().collect { tile -> model.endPageShown(tile?.page, tile?.top ?: 0) }
        else model.endPageShown(null)
    }
    val scope = rememberCoroutineScope()
    var keyScroll by remember { mutableStateOf<Job?>(null) }
    ReaderZoomBox(state.pages.first().chapterId, options.doubleTap, Modifier.fillMaxSize(), active = !state.loading) { zoomed ->
    ReaderVolumeKeys(options.volume && keysEnabled && !zoomed && !state.loading, options.invertVolume) { direction ->
        if (keyScroll?.isActive != true) keyScroll = scope.launch {
            if ((direction > 0 && !list.canScrollForward) || (direction < 0 && !list.canScrollBackward)) {
                if (direction > 0 && state.atSeriesEnd) finished()
                else if (options.continuous) { if (direction > 0) model.prefetchNext(true, retry = true) else model.adjacent(direction) }
            } else list.scrollBy(direction * list.layoutInfo.viewportSize.height * .85f)
        }
    }
    val threshold = with(LocalDensity.current) { 64.dp.toPx() }
    val boundary = remember(state.pages.first().chapterId, threshold) { ReaderBoundaryDrag(threshold) }
    val mayContinue by rememberUpdatedState(options.continuous && !zoomed && !state.loading && state.error == null && restored)
    val mayFinish by rememberUpdatedState(state.atSeriesEnd && !zoomed && !state.loading && state.error == null && restored && keysEnabled)
    val onFinished by rememberUpdatedState(finished)
    val connection = remember(list, boundary) { object : NestedScrollConnection {
        private var gestureStarted = false
        private var finishGesture = false
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source == NestedScrollSource.UserInput && !gestureStarted) {
                gestureStarted = true
                // Reaching the end card in this drag must not also dismiss it.
                finishGesture = mayFinish && !list.canScrollForward
            }
            return Offset.Zero
        }
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source == NestedScrollSource.UserInput && boundary.drag(available.y,
                    !list.canScrollForward && (if (mayFinish) finishGesture else mayContinue))) {
                if (mayFinish) onFinished() else model.prefetchNext(true, retry = true)
            }
            return Offset.Zero
        }
        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            boundary.reset(); gestureStarted = false; finishGesture = false
            return Velocity.Zero
        }
    } }
    LazyColumn(state = list, userScrollEnabled = !zoomed && !state.loading,
        modifier = Modifier.fillMaxSize().nestedScroll(connection).testTag("online-strip")) {
        items(tiles, key = { it.key }) { tile ->
            val visible = list.layoutInfo.visibleItemsInfo.any { it.key == tile.key }
            val requestAllowed = !nearbyOnly || visible
            if (tile.bottom == null) OnlineDimensions(model, tile.page, requestAllowed)
            else OnlineReaderImage(model, tile.page, width, visible,
                Modifier.fillMaxWidth().aspectRatio(tile.page.width!!.toFloat() / (tile.bottom - tile.top)), tile.top, tile.bottom,
                requestAllowed = requestAllowed)
        }
        if (state.atSeriesEnd) item("series-end") { ReaderSeriesEnd() }
        else if (!state.nextRequested && (state.nextBusy || state.nextError != null)) item("next-status") {
            NextChapterStatus(state.nextError, options.continuous, Modifier.readerBottomClearance(LocalReaderChromeVisible.current)) {
                model.prefetchNext(options.continuous, retry = true)
            }
        }
    }
    }
}

@Composable
private fun OnlineDimensions(model: OnlineReaderModel, page: SourcePageResource, requestAllowed: Boolean) {
    var error by remember(page.id) { mutableStateOf<String?>(null) }
    var attempt by remember(page.id) { mutableIntStateOf(0) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val visibility by model.session.state.collectAsState()
    val active = lifecycle.isAtLeast(Lifecycle.State.STARTED) && visibility.foreground && model.repository.isActive()
    val epoch = visibility.visibilityEpoch
    LaunchedEffect(page, attempt, active, epoch, requestAllowed) {
        error = null
        if (active && requestAllowed) try { model.preparePage(page) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            model.prefetchFailed(failure)
            error = if (failure is IOException) failure.message else model.failure(failure)
        }
    }
    Column(Modifier.fillMaxWidth().heightIn(min = 240.dp).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (error == null) { CircularProgressIndicator(); Text("正在读取第 ${page.ordinal} 页尺寸", color = Color.White) }
        else { RequestFeedback(error!!, color = Color.White, persistent = true); ReferenceButton(onClick = { attempt++ }) { Text("重试图片") } }
    }
}
