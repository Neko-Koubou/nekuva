package org.nekosukuriputo.nekuva.core.db

import androidx.room.Room
import coil3.asImage
import coil3.fetch.SourceFetchResult
import coil3.toUri
import com.russhwolf.settings.PreferencesSettings
import java.io.File
import java.util.UUID
import java.util.prefs.Preferences
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.buffer
import org.jetbrains.skia.Bitmap
import org.nekosukuriputo.nekuva.bookmarks.domain.Bookmark
import org.nekosukuriputo.nekuva.bookmarks.domain.BookmarksRepository
import org.nekosukuriputo.nekuva.core.image.LocalImageFetcher
import org.nekosukuriputo.nekuva.core.parser.MangaDataRepository
import org.nekosukuriputo.nekuva.core.prefs.AppSettings
import org.nekosukuriputo.nekuva.core.prefs.ReaderMode
import org.nekosukuriputo.nekuva.history.data.HistoryRepository
import org.nekosukuriputo.nekuva.parsers.model.ContentRating
import org.nekosukuriputo.nekuva.parsers.model.Manga
import org.nekosukuriputo.nekuva.parsers.model.MangaChapter
import org.nekosukuriputo.nekuva.parsers.model.MangaParserSource
import org.nekosukuriputo.nekuva.parsers.model.MangaState
import org.nekosukuriputo.nekuva.reader.ui.prepareWebtoonSlices
import org.nekosukuriputo.nekuva.stats.data.StatsEntity

class PerformanceAndDataSafetyTest {

	private class DbHarness : AutoCloseable {
		private val tempDir = File(System.getProperty("java.io.tmpdir"), "nekuva-perf-test-${UUID.randomUUID()}").apply {
			mkdirs()
		}
		val dbFile = File(tempDir, "test.db")
		private val prefsNode = Preferences.userRoot().node("NekuvaPerfTest_${UUID.randomUUID()}")
		val settings = AppSettings(PreferencesSettings(prefsNode))
		val db: MangaDatabase = getRoomDatabase(Room.databaseBuilder<MangaDatabase>(name = dbFile.absolutePath))
		val mangaDataRepository = MangaDataRepository(db)
		val historyRepository = HistoryRepository(db, settings, mangaDataRepository)
		val bookmarksRepository = BookmarksRepository(db)

		override fun close() {
			runCatching { db.close() }
			runCatching { prefsNode.removeNode() }
			tempDir.deleteRecursively()
		}
	}

	private fun sampleManga(id: Long): Manga {
		val chapters = listOf(
			MangaChapter(
				id = id * 10 + 1,
				title = "Chapter 1",
				number = 1f,
				volume = 0,
				url = "/ch/1",
				scanlator = null,
				uploadDate = 1000L,
				branch = null,
				source = MangaParserSource.SHINIGAMI,
			),
			MangaChapter(
				id = id * 10 + 2,
				title = "Chapter 2",
				number = 2f,
				volume = 0,
				url = "/ch/2",
				scanlator = null,
				uploadDate = 2000L,
				branch = null,
				source = MangaParserSource.SHINIGAMI,
			),
		)
		return Manga(
			id = id,
			title = "Test Manga $id",
			altTitles = emptySet(),
			url = "/manga/$id",
			publicUrl = "https://example.com/manga/$id",
			rating = 0.8f,
			contentRating = ContentRating.SAFE,
			coverUrl = "https://example.com/cover/$id.jpg",
			tags = emptySet(),
			state = MangaState.ONGOING,
			authors = setOf("Author"),
			source = MangaParserSource.SHINIGAMI,
			chapters = chapters,
		)
	}

	@Test
	fun nestedTransactionCommitsAtomicallyAndRollsBackOnFailure() = runBlocking {
		DbHarness().use { h ->
			val manga = sampleManga(3001L)
			h.historyRepository.addOrUpdate(
				manga = manga,
				chapterId = 30011L,
				page = 5,
				scroll = 0,
				percent = 0.25f,
				force = false,
			)
			h.mangaDataRepository.saveReaderMode(manga, ReaderMode.WEBTOON)
			h.bookmarksRepository.addBookmark(
				Bookmark(
					manga = manga,
					pageId = 9001L,
					chapterId = 30011L,
					page = 5,
					scroll = 0,
					imageUrl = "https://example.com/p5.jpg",
					createdAt = 1234L,
					percent = 0.25f,
				),
			)
			// Stats FK points to history.manga_id; verify it succeeds right after addOrUpdate
			h.db.getStatsDao().upsert(StatsEntity(mangaId = manga.id, startedAt = 1000L, duration = 5000L, pages = 3))

			// Second update preserves chapters, reader mode, bookmarks, and updates page cleanly
			h.historyRepository.addOrUpdate(
				manga = manga,
				chapterId = 30011L,
				page = 12,
				scroll = 0,
				percent = 0.5f,
				force = false,
			)

			val history = h.historyRepository.getOne(manga)
			assertNotNull(history)
			assertEquals(12, history.page)
			assertEquals(ReaderMode.WEBTOON, h.mangaDataRepository.getReaderMode(manga.id))
			assertEquals(2, h.db.getChaptersDao().findAll(manga.id).size)
			assertEquals(1, h.bookmarksRepository.observeBookmarks(manga).first().size)

			// Verify rollback inside withTransactionKmp
			assertFailsWith<IllegalStateException> {
				h.db.withTransactionKmp {
					h.mangaDataRepository.saveReaderMode(manga, ReaderMode.STANDARD)
					error("Simulated failure")
				}
			}
			assertEquals(ReaderMode.WEBTOON, h.mangaDataRepository.getReaderMode(manga.id))
		}
	}

	@Test
	fun prepareWebtoonSlicesSplitsTallStripsAndKeepsNormalImagesWhole() {
		val normal = Bitmap().apply { allocN32Pixels(80, 1200) }
		val normalPrepared = prepareWebtoonSlices(normal.asImage(), maxSliceHeight = 2560)
		assertNotNull(normalPrepared)
		assertEquals(1, normalPrepared.slices.size)
		assertEquals(80, normalPrepared.totalWidth)
		assertEquals(1200, normalPrepared.totalHeight)

		val tall = Bitmap().apply { allocN32Pixels(80, 6000) }
		val tallPrepared = prepareWebtoonSlices(tall.asImage(), maxSliceHeight = 2560)
		assertNotNull(tallPrepared)
		assertEquals(3, tallPrepared.slices.size)
		assertEquals(listOf(2560, 2560, 880), tallPrepared.slices.map { it.height })
		assertEquals(6000, tallPrepared.slices.sumOf { it.height })
		assertEquals(80f / 6000f, tallPrepared.aspectRatio, 0.0001f)
	}

	@Test
	fun localImageFetcherReadsMultipleZipEntriesViaCachedZipFs() = runBlocking {
		val tempDir = File(System.getProperty("java.io.tmpdir"), "nekuva-zip-test-${UUID.randomUUID()}").apply {
			mkdirs()
		}
		try {
			val cbz = File(tempDir, "chapter1.cbz")
			val p1Bytes = byteArrayOf(1, 2, 3, 4, 5)
			val p2Bytes = byteArrayOf(10, 20, 30, 40)
			ZipOutputStream(cbz.outputStream()).use { zos ->
				zos.putNextEntry(ZipEntry("001.jpg"))
				zos.write(p1Bytes)
				zos.closeEntry()
				zos.putNextEntry(ZipEntry("002.webp"))
				zos.write(p2Bytes)
				zos.closeEntry()
			}
			val uri1 = "zip:${cbz.toURI().rawPath}#001.jpg".toUri()
			val uri2 = "zip:${cbz.toURI().rawPath}#002.webp".toUri()
			val res1 = LocalImageFetcher(uri1).fetch() as SourceFetchResult
			val res2 = LocalImageFetcher(uri2).fetch() as SourceFetchResult
			assertEquals("image/jpeg", res1.mimeType)
			assertEquals("image/webp", res2.mimeType)
			assertContentEquals(p1Bytes, res1.source.source().use { it.readByteArray() })
			assertContentEquals(p2Bytes, res2.source.source().use { it.readByteArray() })
			assertNull(LocalImageFetcher("https://example.com/a.jpg".toUri()).fetch())
		} finally {
			tempDir.deleteRecursively()
		}
	}
}
