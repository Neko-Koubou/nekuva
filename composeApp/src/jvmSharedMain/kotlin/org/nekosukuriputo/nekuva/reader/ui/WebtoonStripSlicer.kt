package org.nekosukuriputo.nekuva.reader.ui

import androidx.compose.ui.graphics.ImageBitmap
import coil3.Image
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A GPU-safe vertical slice of a webtoon strip page. */
data class WebtoonSlice(
    val bitmap: ImageBitmap,
    val width: Int,
    val height: Int,
)

/**
 * Sliced representation of a single webtoon page ready to render without RenderThread upload stalls
 * or max-texture-size failures on ultra-tall strips.
 */
data class PreparedWebtoonPage(
    val totalWidth: Int,
    val totalHeight: Int,
    val slices: List<WebtoonSlice>,
    val byteCount: Long,
) {
    val aspectRatio: Float get() = if (totalHeight > 0) totalWidth.toFloat() / totalHeight.toFloat() else 0f
}

/** Max vertical slice height (fits safely under all Android/iOS/Desktop GPU texture limits). */
const val WEBTOON_MAX_SLICE_HEIGHT = 2560

/** Split [image] into GPU-ready vertical slices when its height exceeds [maxSliceHeight]. */
expect fun prepareWebtoonSlices(
    image: Image,
    maxSliceHeight: Int = WEBTOON_MAX_SLICE_HEIGHT,
): PreparedWebtoonPage?

/**
 * Thread-safe byte-bounded LRU cache of [PreparedWebtoonPage] instances keyed by page cache key.
 * Replaces Coil's single-bitmap MemoryCache for webtoon pages so strips aren't stored twice in RAM.
 */
class WebtoonPageMemoryCache(
    private val maxBytes: Long = 160L * 1024L * 1024L,
) {
    private val lock = Any()
    private val entries = LinkedHashMap<String, PreparedWebtoonPage>()
    private var currentBytes: Long = 0L
    private val inFlight = HashMap<String, CompletableDeferred<PreparedWebtoonPage?>>()

    fun get(key: String): PreparedWebtoonPage? = synchronized(lock) {
        val existing = entries.remove(key) ?: return@synchronized null
        entries[key] = existing
        existing
    }

    fun put(key: String, page: PreparedWebtoonPage) {
        synchronized(lock) {
            val prev = entries.remove(key)
            if (prev != null) {
                currentBytes -= prev.byteCount
            }
            if (page.byteCount > maxBytes) {
                return
            }
            entries[key] = page
            currentBytes += page.byteCount
            val it = entries.entries.iterator()
            while (currentBytes > maxBytes && it.hasNext()) {
                val eldest = it.next()
                currentBytes -= eldest.value.byteCount
                it.remove()
            }
        }
    }

    fun clear() = synchronized(lock) {
        entries.clear()
        currentBytes = 0L
    }

    internal fun acquireOrJoinInFlight(key: String): Pair<CompletableDeferred<PreparedWebtoonPage?>, Boolean> =
        synchronized(lock) {
            val existing = inFlight[key]
            if (existing != null) {
                existing to false
            } else {
                val created = CompletableDeferred<PreparedWebtoonPage?>()
                inFlight[key] = created
                created to true
            }
        }

    internal fun finishInFlight(key: String, deferred: CompletableDeferred<PreparedWebtoonPage?>, result: PreparedWebtoonPage?) {
        synchronized(lock) {
            if (inFlight[key] === deferred) {
                inFlight.remove(key)
            }
        }
        deferred.complete(result)
    }

    internal fun failInFlight(key: String, deferred: CompletableDeferred<PreparedWebtoonPage?>) {
        synchronized(lock) {
            if (inFlight[key] === deferred) {
                inFlight.remove(key)
            }
        }
        deferred.complete(null)
    }
}

/**
 * Fetch, decode, slice, and cache a webtoon page using [WebtoonPageMemoryCache], deduplicating
 * concurrent requests from the preloader and visible list items.
 */
suspend fun loadPreparedWebtoonPage(
    loader: ImageLoader,
    request: ImageRequest,
    cacheKey: String,
    cache: WebtoonPageMemoryCache,
): PreparedWebtoonPage? {
    cache.get(cacheKey)?.let { return it }
    val (deferred, isOwner) = cache.acquireOrJoinInFlight(cacheKey)
    if (!isOwner) {
        return deferred.await()
    }
    return try {
        val result = loader.execute(request)
        val prepared = if (result is SuccessResult) {
            withContext(Dispatchers.Default) {
                prepareWebtoonSlices(result.image)
            }
        } else {
            null
        }
        if (prepared != null) {
            cache.put(cacheKey, prepared)
        }
        cache.finishInFlight(cacheKey, deferred, prepared)
        prepared
    } catch (t: Throwable) {
        cache.failInFlight(cacheKey, deferred)
        if (t is kotlinx.coroutines.CancellationException) throw t
        null
    }
}
