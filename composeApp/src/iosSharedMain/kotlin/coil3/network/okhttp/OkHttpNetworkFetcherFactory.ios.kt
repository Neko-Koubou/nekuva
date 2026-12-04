package coil3.network.okhttp

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.network.httpHeaders
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import okio.FileSystem

fun OkHttpNetworkFetcherFactory(
    callFactory: () -> OkHttpClient,
): Fetcher.Factory<Uri> = IosOkHttpNetworkFetcherFactory(callFactory)

private class IosOkHttpNetworkFetcherFactory(
    private val callFactory: () -> OkHttpClient,
) : Fetcher.Factory<Uri> {
    override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
        val scheme = data.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        return IosOkHttpFetcher(data.toString(), options, imageLoader, callFactory)
    }
}

private class IosOkHttpFetcher(
    private val url: String,
    private val options: Options,
    private val imageLoader: ImageLoader,
    private val callFactory: () -> OkHttpClient,
) : Fetcher {
    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        val diskCache = imageLoader.diskCache
        val cacheKey = options.diskCacheKey ?: url

        if (options.diskCachePolicy.readEnabled && diskCache != null) {
            diskCache.openSnapshot(cacheKey)?.let { snapshot ->
                return@withContext SourceFetchResult(
                    source = ImageSource(
                        file = snapshot.data,
                        fileSystem = diskCache.fileSystem,
                        diskCacheKey = cacheKey,
                        closeable = snapshot,
                    ),
                    mimeType = null,
                    dataSource = DataSource.DISK,
                )
            }
        }

        val reqBuilder = Request.Builder().url(url)
        for ((name, values) in options.httpHeaders.asMap()) {
            for (value in values) {
                reqBuilder.addHeader(name, value)
            }
        }

        val call = callFactory().newCall(reqBuilder.build())
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        val response = try {
            call.execute()
        } finally {
            cancelHandle?.dispose()
        }

        response.use { resp ->
            if (!resp.isSuccessful) {
                throw okio.IOException("HTTP ${resp.code}: ${resp.message}")
            }

            val body = resp.body
            val mimeType = body.contentType()?.let { "${it.type}/${it.subtype}" }

            if (options.diskCachePolicy.writeEnabled && diskCache != null) {
                val editor = diskCache.openEditor(cacheKey)
                if (editor != null) {
                    var committed = false
                    try {
                        val written = diskCache.fileSystem.write(editor.data) {
                            writeAll(body.source())
                        }
                        if (written > 0L) {
                            val snapshot = editor.commitAndOpenSnapshot()
                            if (snapshot != null) {
                                committed = true
                                return@withContext SourceFetchResult(
                                    source = ImageSource(
                                        file = snapshot.data,
                                        fileSystem = diskCache.fileSystem,
                                        diskCacheKey = cacheKey,
                                        closeable = snapshot,
                                    ),
                                    mimeType = mimeType,
                                    dataSource = DataSource.NETWORK,
                                )
                            }
                        }
                    } catch (e: Throwable) {
                        if (!committed) runCatching { editor.abort() }
                        if (e is kotlinx.coroutines.CancellationException) throw e
                    }
                    if (!committed) runCatching { editor.abort() }
                }
            }

            val buffer = Buffer()
            val source = body.source()
            try {
                source.readAll(buffer)
            } finally {
                runCatching { source.close() }
            }
            SourceFetchResult(
                source = ImageSource(source = buffer, fileSystem = FileSystem.SYSTEM),
                mimeType = mimeType,
                dataSource = DataSource.NETWORK,
            )
        }
    }
}
