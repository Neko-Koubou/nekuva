package org.nekosukuriputo.nekuva.core.image

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import okio.Path.Companion.toPath
import okio.openZip
import org.nekosukuriputo.nekuva.core.util.MimeTypes
import org.nekosukuriputo.nekuva.core.util.ext.toFile

/**
 * Loads local manga page/cover images that Coil can't fetch by default:
 * - `zip:/path/Manga.cbz#chapter/page.jpg` — an entry inside a .cbz.
 * - `file:/path/Manga/chapter/page.jpg` — a plain file.
 *
 * Mirrors how [org.nekosukuriputo.nekuva.local.data.input.LocalMangaParser] builds the URIs.
 * Uses [toFile] so Windows drive-letter paths (`/D:/...`) resolve correctly — see CLAUDE.md §4.6.
 */
class LocalImageFetcher(
    private val uri: Uri,
) : Fetcher {

    override suspend fun fetch(): FetchResult? = runInterruptible(Dispatchers.IO) {
        // java.net.URI parses the scheme reliably (coil3.Uri does not for single-slash file: URIs).
        val u = java.net.URI(uri.toString())
        when (u.scheme) {
            "zip" -> {
                val entry = u.fragment ?: return@runInterruptible null
                val zipPath = u.toFile().toOkioPath()
                val entryPath = (if (entry.startsWith("/")) entry else "/$entry").toPath()
                val zipFs = obtainZipFileSystem(zipPath)
                SourceFetchResult(
                    source = ImageSource(file = entryPath, fileSystem = zipFs),
                    mimeType = MimeTypes.getMimeTypeFromExtension(entryPath.name),
                    dataSource = DataSource.DISK,
                )
            }
            "file", null -> {
                val filePath = u.toFile().toOkioPath()
                SourceFetchResult(
                    source = ImageSource(file = filePath, fileSystem = FileSystem.SYSTEM),
                    mimeType = MimeTypes.getMimeTypeFromExtension(filePath.name),
                    dataSource = DataSource.DISK,
                )
            }
            else -> null
        }
    }

    class Factory : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            // Match on the raw string: coil3.Uri.scheme is unreliable for "file:/D:/..." (single slash).
            val s = data.toString()
            return if (s.startsWith("zip:") || s.startsWith("file:")) LocalImageFetcher(data) else null
        }
    }

    private companion object {
        private const val MAX_CACHED_ZIPS = 6
        private val zipCacheLock = Any()
        private val zipCache = ArrayList<CachedZip>(MAX_CACHED_ZIPS)

        private data class CachedZip(
            val pathKey: String,
            val fs: FileSystem,
            val lastModifiedMillis: Long?,
            val size: Long?,
        )

        private fun obtainZipFileSystem(zipPath: Path): FileSystem {
            val meta = FileSystem.SYSTEM.metadataOrNull(zipPath)
            val key = zipPath.toString()
            val mod = meta?.lastModifiedAtMillis
            val sz = meta?.size
            synchronized(zipCacheLock) {
                val existingIdx = zipCache.indexOfFirst { it.pathKey == key }
                if (existingIdx >= 0) {
                    val cached = zipCache[existingIdx]
                    if (cached.lastModifiedMillis == mod && cached.size == sz) {
                        if (existingIdx != zipCache.lastIndex) {
                            zipCache.removeAt(existingIdx)
                            zipCache.add(cached)
                        }
                        return cached.fs
                    }
                    zipCache.removeAt(existingIdx)
                }
            }
            val opened = FileSystem.SYSTEM.openZip(zipPath)
            synchronized(zipCacheLock) {
                val dupIdx = zipCache.indexOfFirst { it.pathKey == key }
                if (dupIdx >= 0) {
                    val existing = zipCache[dupIdx]
                    if (existing.lastModifiedMillis == mod && existing.size == sz) {
                        return existing.fs
                    }
                    zipCache.removeAt(dupIdx)
                }
                if (zipCache.size >= MAX_CACHED_ZIPS) {
                    zipCache.removeAt(0)
                }
                zipCache.add(CachedZip(key, opened, mod, sz))
            }
            return opened
        }
    }
}
