package io.github.sekari.data

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LibraryDatabaseMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "library-migration-${UUID.randomUUID()}.db"

    @get:Rule
    val migration = MigrationTestHelper(instrumentation, LibraryDatabase::class.java)

    @After
    fun cleanUp() {
        context.deleteDatabase(name)
    }

    @Test
    fun migrationPreservesLegacyIdsLabelsLinksAndSourcesWithoutInferringNewFields() =
        runBlocking {
            val url = "https://link.ridi.com/legacy?source=share&part=1#detail"
            val rawInput = "공유한 제목\n$url"
            migration.createDatabase(name, 1).use { db ->
                db.execSQL("INSERT INTO works (id, title, kind) VALUES (7, '입력한 제목', 'UNKNOWN')")
                db.execSQL("INSERT INTO editions (id, workId, label) VALUES (15, 7, '1권 소장판')")
                db.execSQL(
                    """
                    INSERT INTO platform_links
                        (id, editionId, platform, url, rawInput, titleCandidate, platformSource, externalId, contributors, urlSource)
                    VALUES (31, 15, 'RIDI', ?, ?, '공유한 제목', 'URL', 'legacy-42', '공유한 작가', 'SHARED_TEXT')
                    """.trimIndent(),
                    arrayOf(url, rawInput),
                )
            }
            migration.runMigrationsAndValidate(name, 2, true).use { db ->
                db.query("SELECT COUNT(*) FROM holding_ranges").use { rows ->
                    rows.moveToFirst()
                    assertEquals(0L, rows.getLong(0))
                }
            }
            val db = Room.databaseBuilder(context, LibraryDatabase::class.java, name).build()
            try {
                val entry = db
                    .dao()
                    .observeEntries()
                    .first()
                    .single()
                assertEquals(Work(id = 7, title = "입력한 제목", kind = "UNKNOWN"), entry.work)
                assertEquals(Edition(id = 15, workId = 7, label = "1권 소장판"), entry.edition)
                assertEquals(
                    PlatformLink(
                        id = 31,
                        editionId = 15,
                        platform = "RIDI",
                        url = url,
                        rawInput = rawInput,
                        titleCandidate = "공유한 제목",
                        platformSource = "URL",
                        externalId = "legacy-42",
                        contributors = "공유한 작가",
                        urlSource = "SHARED_TEXT",
                    ),
                    entry.links.single(),
                )
            } finally {
                db.close()
            }
        }

    @Test
    fun freshSchemaKeepsOriginalRangesPerPlatformAndEditionWithOptionalLinks() =
        runBlocking {
            val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
            try {
                val dao = db.dao()
                val work = Work(title = "새 작품", kind = "COMIC", authorDisplay = "표시 작가", coverFileName = "cover.jpg")
                val workId = dao.insertWork(work)
                val volumeId = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.VOLUME))
                val episodeId = dao.insertEdition(Edition(workId = workId, unit = EditionUnit.EPISODE))
                val linked = PlatformLink(
                    editionId = volumeId,
                    platform = "RIDI",
                    url = "https://link.ridi.com/shared",
                    finalUrl = "https://ridibooks.com/books/123",
                )
                val ridiId = dao.insertLink(linked)
                val seriesId = dao.insertLink(PlatformLink(editionId = volumeId, platform = "NAVER_SERIES"))
                val episodeLinkId = dao.insertLink(PlatformLink(editionId = episodeId, platform = "NAVER_SERIES"))
                dao.insertHoldingRange(HoldingRange(platformLinkId = ridiId, startNumber = 1, endNumber = 10))
                dao.insertHoldingRange(HoldingRange(platformLinkId = seriesId, startNumber = 1, endNumber = 3))
                dao.insertHoldingRange(HoldingRange(platformLinkId = seriesId, startNumber = 7, endNumber = 7))
                dao.insertHoldingRange(HoldingRange(platformLinkId = episodeLinkId, startNumber = 1, endNumber = 3))

                val entries = dao.observeEntries().first().associateBy { it.edition.unit }
                assertEquals(work.copy(id = workId), entries.getValue(EditionUnit.VOLUME).work)
                assertEquals(linked.copy(id = ridiId), dao.findLink(volumeId, requireNotNull(linked.url)))
                assertEquals(
                    episodeLinkId,
                    entries
                        .getValue(EditionUnit.EPISODE)
                        .links
                        .single()
                        .id,
                )
                assertThrows(IllegalArgumentException::class.java) {
                    HoldingRange(platformLinkId = ridiId, startNumber = 0, endNumber = 2)
                }
                assertThrows(IllegalArgumentException::class.java) {
                    HoldingRange(platformLinkId = ridiId, startNumber = 2, endNumber = 1)
                }
                val sql = db.openHelper.writableDatabase
                assertThrows(SQLiteConstraintException::class.java) {
                    sql.execSQL("INSERT INTO holding_ranges (platformLinkId, startNumber, endNumber) VALUES (-1, 1, 3)")
                }
                sql.query("SELECT platformLinkId, startNumber, endNumber FROM holding_ranges ORDER BY id").use { rows ->
                    val ranges = buildList {
                        while (rows.moveToNext()) add(rows.getLong(0) to rows.getLong(1)..rows.getLong(2))
                    }
                    val expected = listOf(ridiId to 1L..10L, seriesId to 1L..3L, seriesId to 7L..7L, episodeLinkId to 1L..3L)
                    assertEquals(expected, ranges)
                }
            } finally {
                db.close()
            }
        }
}
