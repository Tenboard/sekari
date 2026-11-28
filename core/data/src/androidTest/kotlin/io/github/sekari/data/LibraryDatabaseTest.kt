package io.github.sekari.data

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryDatabaseTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun freshSchemaKeepsOriginalRangesPerPlatformAndEditionWithOptionalLinks() =
        runBlocking {
            val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
            try {
                assertEquals(1, db.openHelper.writableDatabase.version)
                db.openHelper.readableDatabase
                    .query(
                        "SELECT name FROM sqlite_master WHERE type = 'table' AND name GLOB 'work_merge*'",
                    ).use { rows ->
                        val mergeTables = buildList { while (rows.moveToNext()) add(rows.getString(0)) }
                        assertEquals(listOf("work_merge_commits"), mergeTables)
                    }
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
