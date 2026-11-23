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
    fun originalDatabaseKeepsLinkSourcesAndLeavesTheHoldingUnitUnspecified() =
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
            migration.runMigrationsAndValidate(name, 3, true, MIGRATION_2_3).use { db ->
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
                assertEquals(Edition(id = 15, workId = 7), entry.edition)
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
    fun migrationConsolidatesOnlyEqualWorkAndUnitAndKeepsEveryLinkAndRange() =
        runBlocking {
            val sharedUrl = "https://naver.me/shared"
            migration.createDatabase(name, 2).use { db ->
                db.execSQL("INSERT INTO works (id, title, kind) VALUES (1, '작품', 'COMIC'), (2, '작품', 'COMIC')")
                db.execSQL(
                    """
                    INSERT INTO editions (id, workId, label, unit) VALUES
                      (10, 1, '일반판', 'VOLUME'), (20, 1, '특별판', 'VOLUME'), (30, 1, '', 'EPISODE'),
                      (40, 1, '단위 없음', NULL), (50, 2, '소장판', 'VOLUME'), (60, 1, '', NULL)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO platform_links (id, editionId, platform, url, finalUrl, rawInput) VALUES
                      (101, 10, 'RIDI', ?, 'https://ridibooks.com/books/1', '공유 원문 A'),
                      (102, 20, 'NAVER_SERIES', ?, 'https://series.naver.com/comic/detail.series?productNo=1', '공유 원문 B'),
                      (103, 20, 'RIDI', NULL, NULL, NULL), (104, 30, 'NAVER_SERIES', NULL, NULL, NULL),
                      (105, 60, 'RIDI', NULL, NULL, NULL), (106, 50, 'RIDI', NULL, NULL, NULL)
                    """.trimIndent(),
                    arrayOf(sharedUrl, sharedUrl),
                )
                db.execSQL(
                    """
                    INSERT INTO holding_ranges (id, platformLinkId, startNumber, endNumber) VALUES
                      (1, 101, 1, 3), (2, 102, 2, 4), (3, 103, 5, 6), (4, 104, 1, 12), (5, 106, 1, 1)
                    """.trimIndent(),
                )
            }

            val db = Room.databaseBuilder(context, LibraryDatabase::class.java, name).addMigrations(MIGRATION_2_3).build()
            try {
                val dao = db.dao()
                val detail = requireNotNull(dao.observeWorkDetail(1).first())
                val units = detail.editions.associateBy { it.edition.unit }
                assertEquals(setOf(EditionUnit.VOLUME, EditionUnit.EPISODE, null), units.keys)
                val volume = units.getValue(EditionUnit.VOLUME)
                assertEquals(10L, volume.edition.id)
                val ranges = volume.holdings.associate { link -> link.id to link.ranges.single() }
                assertEquals(
                    mapOf(
                        101L to HoldingRange(1, 101, 1, 3),
                        102L to HoldingRange(2, 102, 2, 4),
                        103L to HoldingRange(3, 103, 5, 6),
                    ),
                    ranges,
                )
                val links = dao.findLinks(volume.edition.id, sharedUrl)
                assertEquals(listOf("공유 원문 A", "공유 원문 B"), links.map(PlatformLink::rawInput))
                assertEquals(listOf("RIDI", "NAVER_SERIES"), links.map(PlatformLink::platform))
                assertEquals(
                    listOf("https://ridibooks.com/books/1", "https://series.naver.com/comic/detail.series?productNo=1"),
                    links.map(PlatformLink::finalUrl),
                )
                assertEquals(
                    HoldingRange(4, 104, 1, 12),
                    units
                        .getValue(EditionUnit.EPISODE)
                        .holdings
                        .single()
                        .ranges
                        .single(),
                )
                assertEquals(
                    105L,
                    units
                        .getValue(null)
                        .holdings
                        .single()
                        .id,
                )
                assertEquals(40L, dao.findEditionId(1, null))
                val otherWorkUnit = requireNotNull(dao.observeWorkDetail(2).first()).editions.single()
                assertEquals(50L, otherWorkUnit.edition.id)
                assertEquals(
                    HoldingRange(5, 106, 1, 1),
                    otherWorkUnit.holdings
                        .single()
                        .ranges
                        .single(),
                )
                assertEquals(
                    0,
                    db.openHelper.readableDatabase
                        .query("PRAGMA foreign_key_check")
                        .use { it.count },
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
                sql.execSQL("INSERT INTO editions (workId, unit) VALUES (?, '$UNSPECIFIED_UNIT')", arrayOf(workId))
                for (unit in listOf("VOLUME", "EPISODE", UNSPECIFIED_UNIT)) {
                    assertThrows(SQLiteConstraintException::class.java) {
                        sql.execSQL("INSERT INTO editions (workId, unit) VALUES (?, ?)", arrayOf<Any>(workId, unit))
                    }
                }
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
