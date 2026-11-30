package com.flux.manga.data

import android.graphics.Bitmap

/** One process budget for retained decoded images. UI-owned pixels are never recycled here. */
internal class DisplayBitmapStore<K : Any>(private val reader: Boolean = false, private val preview: Boolean = false) {
    private val owner = Any()
    fun get(key: K): Bitmap? = synchronized(entries) { entries[owner to key]?.bitmap }
    fun put(key: K, bitmap: Bitmap) = synchronized(entries) {
        val id = owner to key
        entries.remove(id)?.let(::discard)
        if (bitmap.allocationByteCount <= capacity) {
            entries[id] = Entry(bitmap, reader, preview)
            bytes += bitmap.allocationByteCount
            if (!reader) coverBytes += bitmap.allocationByteCount
            if (preview) previewBytes += bitmap.allocationByteCount
        }
        while (bytes > capacity) {
            // Keep a long reading session's old thumbnails from displacing every sharp tile.
            val victim = (if (coverBytes > capacity / 8) entries.entries.firstOrNull { !it.value.reader } else null)
                ?: (if (previewBytes > capacity / 4) entries.entries.firstOrNull { it.value.preview } else null)
                ?: entries.entries.firstOrNull { it.value.reader && !it.value.preview } ?: entries.entries.first()
            discard(victim.value)
            entries.remove(victim.key)
        }
    }
    fun remove(key: K) = synchronized(entries) { entries.remove(owner to key)?.also(::discard)?.bitmap }
    fun evictAll() = synchronized(entries) {
        val iterator = entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key.first === owner) { discard(entry.value); iterator.remove() }
        }
    }
    companion object {
        val capacity = minOf(Runtime.getRuntime().maxMemory() / 4, 128L * 1024 * 1024).toInt()
        private data class Entry(val bitmap: Bitmap, val reader: Boolean, val preview: Boolean)
        private val entries = LinkedHashMap<Pair<Any, Any>, Entry>(32, .75f, true)
        private var bytes = 0L
        private var coverBytes = 0L
        private var previewBytes = 0L
        private fun discard(entry: Entry) {
            bytes -= entry.bitmap.allocationByteCount
            if (!entry.reader) coverBytes -= entry.bitmap.allocationByteCount
            if (entry.preview) previewBytes -= entry.bitmap.allocationByteCount
        }
        fun trimMemory(level: Int) = synchronized(entries) {
            val target = if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) 0L else capacity / 2L
            if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
                val iterator = entries.iterator()
                while (bytes > target && iterator.hasNext()) {
                    val entry = iterator.next(); discard(entry.value); iterator.remove()
                }
            }
        }
    }
}
