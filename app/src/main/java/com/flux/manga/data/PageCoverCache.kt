package com.flux.manga.data

import android.graphics.Bitmap
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Cells share one disk lookup and transport. A started download can finish when its cell scrolls away. */
internal class PageCoverCache(private val scope: CoroutineScope, private val active: () -> Boolean) {
    private val lock = Any()
    private var epoch = 0L
    private val changes = MutableStateFlow(0L)
    val revision = changes.asStateFlow()
    private val images = DisplayBitmapStore<Pair<String, String>>()
    private class Request(val priority: ContentPriorityContext, val generation: Long) {
        val image = CompletableDeferred<Bitmap?>()
        lateinit var task: Deferred<Bitmap?>
        var consumers = 0
        var loading = false
    }
    private val pending = mutableMapOf<Pair<String, String>, Request>()
    private val failures = object : LinkedHashMap<Pair<String, String>, Pair<Long, Exception>>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, String>, Pair<Long, Exception>>?) = size > 128
    }
    fun retry(source: String, manga: String) = synchronized(lock) { failures.remove(source to manga); Unit }
    private val diskPermits = Semaphore(4)
    private val writePermits = Semaphore(2)

    /** Read during initial composition so a returning cell never starts with a blank frame. */
    fun peek(source: String, manga: String): Bitmap? = synchronized(lock) {
        if (active()) images.get(source to manga) else null
    }

    suspend fun get(source: String, manga: String, readCached: suspend () -> Bitmap?,
        persist: (suspend (Bitmap) -> Unit)? = null, awaitStored: Boolean = false, load: suspend () -> Bitmap): Bitmap =
        requireNotNull(resolve(source, manga, readCached, persist, awaitStored, load))

    /** CBZ and unavailable-source covers only use local storage. */
    suspend fun getOrNull(source: String, manga: String, load: suspend () -> Bitmap?): Bitmap? =
        resolve(source, manga, null, null, false, load)

    private suspend fun resolve(source: String, manga: String, readCached: (suspend () -> Bitmap?)?,
        persist: (suspend (Bitmap) -> Unit)?, awaitStored: Boolean, load: suspend () -> Bitmap?): Bitmap? {
        currentCoroutineContext().ensureActive()
        if (!active()) throw CancellationException()
        val key = source to manga
        val priority = currentCoroutineContext()[ContentPriorityContext]?.priority ?: ContentPriority.COVER
        val work = synchronized(lock) {
            if (!active()) throw CancellationException()
            val existing = pending[key]?.takeUnless { it.task.isCancelled }
            val memory = images.get(key)
            if (memory != null && !awaitStored) return memory
            failures[key]?.let { (until, failure) ->
                if (android.os.SystemClock.elapsedRealtime() < until) throw failure else failures.remove(key)
            }
            val request = existing ?: run {
                val created = Request(ContentPriorityContext(priority), epoch)
                created.task = scope.async(created.priority, start = CoroutineStart.LAZY) {
                    try {
                        val cached = readCached?.let { diskPermits.withPermit { readDisplayCache { it() } } }
                        suspend fun fetch(): Bitmap? {
                            synchronized(lock) { ensureActive(); created.loading = true }
                            return load()
                        }
                        val reusable = memory?.takeIf { !awaitStored || persist != null }
                        val bitmap = cached ?: reusable ?: if (readCached == null) diskPermits.withPermit { fetch() }
                            else ContentRequests.run(source, ContentPriority.COVER) { fetch() }
                        ensureActive()
                        synchronized(lock) {
                            ensureActive()
                            if (created.generation != epoch || !active()) throw CancellationException()
                            if (bitmap != null) images.put(key, bitmap)
                        }
                        created.image.complete(bitmap)
                        if (cached == null && bitmap != null && persist != null) writePermits.withPermit { persist(bitmap) }
                        bitmap
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) {
                        synchronized(lock) {
                            ensureActive()
                            if (!created.image.isCompleted && created.priority.priority <= ContentPriority.COVER && created.generation == epoch && active())
                                failures[key] = (android.os.SystemClock.elapsedRealtime() + 30_000L) to failure
                        }
                        if (created.image.isCompleted) android.util.Log.w("FluxCache", "Cover cache write failed")
                        throw failure
                    }
                }
                pending[key] = created
                created.task.invokeOnCompletion { cause ->
                    if (cause != null) created.image.completeExceptionally(cause)
                    synchronized(lock) { if (pending[key] === created) pending.remove(key) }
                }
                created
            }
            ContentRequests.promote(request.priority, priority)
            request.consumers++
            request
        }
        try {
            work.task.start()
            val bitmap = if (awaitStored) work.task.await() else work.image.await()
            currentCoroutineContext().ensureActive()
            synchronized(lock) { if (work.generation != epoch || !active()) throw CancellationException() }
            return bitmap
        } finally {
            synchronized(lock) {
                if (--work.consumers == 0 && !work.loading && pending[key] === work && !work.image.isCompleted) {
                    pending.remove(key)
                    work.task.cancel()
                }
            }
        }
    }

    fun cancelPending(source: String, manga: String) = synchronized(lock) {
        pending.remove(source to manga)?.task?.cancel()
        Unit
    }

    fun remove(source: String, manga: String) = synchronized(lock) {
        val key = source to manga
        pending.remove(key)?.task?.cancel()
        failures.remove(key)
        images.remove(key)
        changes.value++
        Unit
    }

    fun clear() = synchronized(lock) {
        pause(retainImages = false)
    }

    fun pause(retainImages: Boolean) = synchronized(lock) {
        epoch++
        val jobs = pending.values.toList()
        pending.clear()
        failures.clear()
        jobs.forEach { it.task.cancel() }
        if (!retainImages) { images.evictAll(); changes.value++ }
    }
}
