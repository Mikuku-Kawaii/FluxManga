package com.flux.manga.ui.pages

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.flux.manga.data.ContentPriority
import com.flux.manga.data.ContentPriorityContext
import com.flux.manga.data.ContentRequests
import com.flux.manga.data.DisplayBitmapStore
import com.flux.manga.data.ReaderEncodedCache
import com.flux.manga.data.ResourceKey
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Called on Main. A visible consumer adopts the existing producer, including its network ticket. */
internal class ReaderRequests<K : Any, V>(private val scope: CoroutineScope) {
    private class Work<V>(val priority: ContentPriorityContext, val result: Deferred<V>, var users: Int = 0)
    private val pending = mutableMapOf<K, Work<V>>()
    fun contains(key: K) = key in pending

    suspend fun get(key: K, load: suspend () -> V): V {
        val priority = currentCoroutineContext()[ContentPriorityContext] ?: ContentPriorityContext(ContentPriority.READER)
        val work = pending[key]?.takeUnless { it.result.isCancelled } ?: Work(priority, scope.async(priority, start = CoroutineStart.LAZY) { load() })
            .also { pending[key] = it }
        ContentRequests.promote(work.priority, priority.priority)
        work.users++
        try {
            return work.result.await()
        } finally {
            if (--work.users == 0 && pending[key] === work) {
                pending.remove(key)
                work.result.cancel()
            }
        }
    }

    fun clear() {
        val work = pending.values.toList()
        pending.clear()
        work.forEach { it.result.cancel() }
    }
}

internal const val READER_PREVIEW_WIDTH = 160

internal data class ReaderBitmapKey(val chapter: String, val page: String, val width: Int, val top: Int, val bottom: Int?) {
    // A whole-page thumbnail has the same crop at every display width.
    fun previewKey() = if (bottom == null) copy(width = 0) else this
}

internal class ReaderTileImages(
    private val scope: CoroutineScope,
    private val files: ReaderEncodedCache,
    private val fileKey: (ReaderBitmapKey) -> ResourceKey,
    private val activeEpoch: () -> Long?,
    private val writeFailed: (IOException) -> Unit = {},
) {
    private val pixels = DisplayBitmapStore<ReaderBitmapKey>(reader = true)
    private val previews = DisplayBitmapStore<ReaderBitmapKey>(reader = true, preview = true)
    private val requests = ReaderRequests<ReaderBitmapKey, Bitmap>(scope)
    private val previewReads = ReaderRequests<ReaderBitmapKey, Bitmap?>(scope)
    private val previewJobs = SupervisorJob(scope.coroutineContext[Job])

    fun cached(key: ReaderBitmapKey) = if (activeEpoch() != null) pixels.get(key) else null
    fun cachedPreview(key: ReaderBitmapKey, spreadWidth: Int? = null): Bitmap? {
        if (activeEpoch() == null) return null
        if (spreadWidth != null && key.bottom == null) {
            // Appending a chapter can turn the single last page into half of a spread.
            val otherWidth = if (key.width == spreadWidth) spreadWidth / 2 else spreadWidth
            pixels.get(key.copy(width = otherWidth))?.let { return it }
        }
        return previews.get(key.previewKey())
    }

    private fun epoch() = activeEpoch() ?: throw CancellationException("Reader inactive")
    private suspend fun checkEpoch(value: Long) {
        currentCoroutineContext().ensureActive()
        if (activeEpoch() != value) throw CancellationException("Reader changed")
    }

    suspend fun image(key: ReaderBitmapKey, load: suspend () -> Bitmap): Bitmap {
        cached(key)?.let { return it }
        return requests.get(key) {
            val generation = epoch()
            val image = load()
            try { checkEpoch(generation) } catch (cancelled: CancellationException) { image.recycle(); throw cancelled }
            pixels.put(key, image)
            val previewKey = key.previewKey()
            if (previews.get(previewKey) == null) scope.launch(previewJobs) { makePreview(previewKey, image, generation) }
            image
        }
    }

    suspend fun preview(key: ReaderBitmapKey): Bitmap? {
        cachedPreview(key)?.let { return it }
        val previewKey = key.previewKey()
        return previewReads.get(previewKey) { readPreview(previewKey) }
    }

    private suspend fun readPreview(key: ReaderBitmapKey): Bitmap? {
        val generation = epoch()
        val bytes = files.read(fileKey(key)) { activeEpoch() == generation } ?: return null
        return try {
            val image = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
            checkEpoch(generation)
            image?.also { previews.put(key, it) }
        } finally { bytes.fill(0) }
    }

    suspend fun warmPreview(key: ReaderBitmapKey, loadSmall: suspend () -> Bitmap) {
        if (cached(key) != null || cachedPreview(key) != null) return
        val previewKey = key.previewKey()
        previewReads.get(previewKey) {
            val generation = epoch()
            readPreview(previewKey) ?: cachedPreview(key) ?: makePreview(previewKey, loadSmall(), generation)
        }
    }

    private suspend fun makePreview(key: ReaderBitmapKey, image: Bitmap, generation: Long): Bitmap {
        val small = withContext(Dispatchers.Default) {
            val width = minOf(READER_PREVIEW_WIDTH, image.width)
            val height = (image.height.toLong() * width / image.width).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(image, width, height, true)
        }
        checkEpoch(generation)
        previews.get(key)?.let { return it }
        previews.put(key, small)
        // Only the small image is held while waiting for the disk writer.
        scope.launch(previewJobs) { writePreview(key, small, generation) }
        return small
    }

    private suspend fun writePreview(key: ReaderBitmapKey, small: Bitmap, generation: Long) {
        val bytes = withContext(Dispatchers.Default) {
            ByteArrayOutputStream().use { out ->
                if (!small.compress(Bitmap.CompressFormat.WEBP_LOSSY, 85, out)) return@withContext null
                out.toByteArray()
            }
        }
        try {
            checkEpoch(generation)
            if (bytes == null) throw IOException("预览编码失败")
            files.write(fileKey(key), bytes) { activeEpoch() == generation }
        } catch (failure: IOException) {
            checkEpoch(generation)
            writeFailed(failure)
        } finally { bytes?.fill(0) }
    }

    fun clear() {
        requests.clear()
        previewReads.clear()
        previewJobs.cancelChildren()
        pixels.evictAll()
        previews.evictAll()
    }
}
