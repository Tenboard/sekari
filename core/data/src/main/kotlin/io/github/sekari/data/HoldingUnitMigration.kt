package io.github.sekari.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TEMP TABLE unit_groups AS
            SELECT MIN(id) AS id, workId, COALESCE(unit, '$UNSPECIFIED_UNIT') AS unit
            FROM editions GROUP BY workId, COALESCE(unit, '$UNSPECIFIED_UNIT')
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX temp.group_by_work_unit ON unit_groups(workId, unit)")
        db.execSQL(
            """
            CREATE TEMP TABLE saved_links AS
            SELECT l.id, g.id AS editionId, l.platform, l.url, l.rawInput, l.titleCandidate, l.platformSource,
                   l.externalId, l.contributors, l.urlSource, l.finalUrl
            FROM platform_links l
            JOIN editions e ON e.id = l.editionId
            JOIN unit_groups g ON g.workId = e.workId AND g.unit = COALESCE(e.unit, '$UNSPECIFIED_UNIT')
            """.trimIndent(),
        )
        db.execSQL("CREATE TEMP TABLE saved_ranges AS SELECT * FROM holding_ranges")
        db.execSQL("CREATE TEMP TABLE edition_sequence AS SELECT seq FROM sqlite_sequence WHERE name = 'editions'")
        // Detach children before rebuilding their parent. Both foreign keys use ON DELETE RESTRICT.
        db.execSQL("DELETE FROM holding_ranges")
        db.execSQL("DELETE FROM platform_links")
        db.execSQL("DROP TABLE editions")
        db.execSQL(
            """
            CREATE TABLE editions (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, workId INTEGER NOT NULL, unit TEXT NOT NULL,
                FOREIGN KEY(workId) REFERENCES works(id) ON UPDATE RESTRICT ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX index_editions_workId_unit ON editions(workId, unit)")
        db.execSQL("INSERT INTO editions (id, workId, unit) SELECT id, workId, unit FROM unit_groups")
        db.execSQL(
            """
            UPDATE sqlite_sequence SET seq = (SELECT seq FROM edition_sequence)
            WHERE name = 'editions' AND EXISTS (SELECT 1 FROM edition_sequence)
            """.trimIndent(),
        )
        // The same shared URL can have different platform or final URL records in the old groups.
        db.execSQL("DROP INDEX index_platform_links_editionId_url")
        db.execSQL("CREATE INDEX index_platform_links_editionId_url ON platform_links(editionId, url)")
        db.execSQL(
            """
            INSERT INTO platform_links (id, editionId, platform, url, rawInput, titleCandidate, platformSource,
                                        externalId, contributors, urlSource, finalUrl)
            SELECT id, editionId, platform, url, rawInput, titleCandidate, platformSource,
                   externalId, contributors, urlSource, finalUrl FROM saved_links
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT INTO holding_ranges (id, platformLinkId, startNumber, endNumber)
            SELECT id, platformLinkId, startNumber, endNumber FROM saved_ranges
            """.trimIndent(),
        )
        db.execSQL("DROP TABLE saved_ranges")
        db.execSQL("DROP TABLE saved_links")
        db.execSQL("DROP TABLE unit_groups")
        db.execSQL("DROP TABLE edition_sequence")
    }
}
