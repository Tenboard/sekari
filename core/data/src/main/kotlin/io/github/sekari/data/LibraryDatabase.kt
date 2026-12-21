package io.github.sekari.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Ignore
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "works")
data class Work(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val kind: String,
    val authorDisplay: String? = null,
    val coverFileName: String? = null,
)

enum class EditionUnit { VOLUME, EPISODE }

internal const val UNSPECIFIED_UNIT = "UNSPECIFIED"

@Entity(
    tableName = "editions",
    foreignKeys = [
        ForeignKey(
            entity = Work::class,
            parentColumns = ["id"],
            childColumns = ["workId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index(value = ["workId", "unit"], unique = true)],
)
@ConsistentCopyVisibility
data class Edition internal constructor(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val workId: Long,
    @ColumnInfo(name = "unit") internal val unitCode: String,
) {
    @Ignore
    constructor(id: Long = 0, workId: Long, unit: EditionUnit? = null) : this(id, workId, unit?.name ?: UNSPECIFIED_UNIT)

    val unit: EditionUnit?
        get() = if (unitCode == UNSPECIFIED_UNIT) null else EditionUnit.valueOf(unitCode)
}

@Entity(
    tableName = "platform_links",
    foreignKeys = [
        ForeignKey(
            entity = Edition::class,
            parentColumns = ["id"],
            childColumns = ["editionId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index(value = ["editionId", "url"])],
)
data class PlatformLink(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val editionId: Long,
    val platform: String,
    val url: String? = null,
    val rawInput: String? = null,
    val titleCandidate: String? = null,
    val platformSource: String? = null,
    val externalId: String? = null,
    val contributors: String? = null,
    val urlSource: String? = if (url == null) null else "USER",
    val finalUrl: String? = null,
)

@Entity(
    tableName = "holding_ranges",
    foreignKeys = [
        ForeignKey(
            entity = PlatformLink::class,
            parentColumns = ["id"],
            childColumns = ["platformLinkId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("platformLinkId")],
)
data class HoldingRange(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val platformLinkId: Long,
    val startNumber: Long,
    val endNumber: Long,
) {
    init {
        require(startNumber in 1..endNumber) { "1 이상의 시작 번호와 그 이상의 끝 번호를 입력해 주세요." }
    }

    internal fun overlaps(numbers: LongRange): Boolean = numbers.first <= endNumber && startNumber <= numbers.last
}

data class LibraryEntry(
    @Embedded val edition: Edition,
    @Relation(parentColumn = "workId", entityColumn = "id") val work: Work,
    @Relation(parentColumn = "id", entityColumn = "editionId") val links: List<PlatformLink>,
)

data class WorkDetailRecord(
    @Embedded val work: Work,
    @Relation(parentColumn = "id", entityColumn = "workId", entity = Edition::class)
    val editions: List<EditionDetailRecord>,
)

data class EditionDetailRecord(
    @Embedded val edition: Edition,
    @Relation(parentColumn = "id", entityColumn = "editionId", entity = PlatformLink::class)
    val holdings: List<PlatformLinkWithRanges>,
)

data class PlatformLinkWithRanges(
    val id: Long,
    val platform: String,
    val url: String?,
    val finalUrl: String?,
    @Relation(parentColumn = "id", entityColumn = "platformLinkId") val ranges: List<HoldingRange>,
)

@Dao
interface LibraryDao {
    @Upsert
    suspend fun upsertHistory(entry: ReadingHistoryEntry)

    @Delete
    suspend fun deleteVisits(visits: List<ReadingHistoryEntry>)

    @Query("SELECT * FROM reading_history WHERE workId = :workId")
    suspend fun findHistory(workId: Long): ReadingHistoryEntry?

    @Query("SELECT COALESCE(MAX(openOrder), 0) FROM reading_history")
    suspend fun latestOpenOrder(): Long

    @Query(
        """
        SELECT h.*, w.id IS NULL AS removedFromLibrary FROM reading_history h
        LEFT JOIN works w ON w.id = h.workId ORDER BY h.openOrder DESC, h.workId DESC
        """,
    )
    fun observeLatestVisitPerWork(): Flow<List<ReadingHistoryItem>>

    @Query("SELECT h.* FROM reading_history h JOIN works w ON w.id = h.workId WHERE w.id IN (:ids)")
    suspend fun historyForExistingWorks(ids: List<Long>): List<ReadingHistoryEntry>

    @Query("SELECT * FROM works ORDER BY id DESC")
    fun observeWorks(): Flow<List<Work>>

    @Transaction
    @Query("SELECT * FROM works WHERE title = :title AND kind = :kind ORDER BY id DESC")
    suspend fun findMatchingWorks(
        title: String,
        kind: String,
    ): List<WorkDetailRecord>

    @Transaction
    @Query("SELECT * FROM works WHERE title = :title ORDER BY id DESC")
    suspend fun findWorksByTitle(title: String): List<WorkDetailRecord>

    @Transaction
    @Query(
        """
        SELECT * FROM works WHERE id IN (
            SELECT editions.workId FROM editions
            JOIN platform_links ON platform_links.editionId = editions.id
            WHERE platform_links.platform = :platform
            AND (platform_links.url IN (:urls) OR platform_links.finalUrl IN (:urls))
        ) ORDER BY id DESC
        """,
    )
    suspend fun findWorksByLinks(
        platform: String,
        urls: List<String>,
    ): List<WorkDetailRecord>

    @Query("SELECT * FROM works WHERE id = :id")
    suspend fun findWork(id: Long): Work?

    @Update
    suspend fun updateWork(work: Work)

    @Query(
        "SELECT EXISTS(SELECT 1 FROM works WHERE coverFileName = :fileName) " +
            "OR EXISTS(SELECT 1 FROM reading_history WHERE coverFileName = :fileName)",
    )
    suspend fun isCoverInUse(fileName: String): Boolean

    @Query(
        "SELECT coverFileName FROM works WHERE coverFileName IS NOT NULL " +
            "UNION SELECT coverFileName FROM reading_history WHERE coverFileName IS NOT NULL",
    )
    suspend fun referencedCoverNames(): List<String>

    @Query("SELECT DISTINCT coverFileName FROM works WHERE id IN (:ids) AND coverFileName IS NOT NULL")
    suspend fun coverNamesForWorks(ids: List<Long>): List<String>

    @Query(
        """
        DELETE FROM holding_ranges WHERE platformLinkId IN (
            SELECT l.id FROM platform_links l JOIN editions e ON e.id = l.editionId WHERE e.workId IN (:ids)
        )
        """,
    )
    suspend fun deleteRangesForWorks(ids: List<Long>)

    @Query("DELETE FROM platform_links WHERE editionId IN (SELECT id FROM editions WHERE workId IN (:ids))")
    suspend fun deleteLinksForWorks(ids: List<Long>)

    @Query("DELETE FROM editions WHERE workId IN (:ids)")
    suspend fun deleteEditionsForWorks(ids: List<Long>)

    // A stale deletion request for an already merged work must not break the chain to a live work.
    @Query(
        """
        WITH RECURSIVE mergedWorks(id) AS (
            SELECT id FROM works WHERE id IN (:ids)
            UNION
            SELECT c.movedWorkId FROM work_merge_commits c JOIN mergedWorks w ON c.keptWorkId = w.id
        )
        DELETE FROM work_merge_commits WHERE keptWorkId IN (SELECT id FROM mergedWorks)
        """,
    )
    suspend fun deleteMergeCommitsForWorks(ids: List<Long>)

    @Query("DELETE FROM works WHERE id IN (:ids)")
    suspend fun deleteWorks(ids: List<Long>): Int

    @Transaction
    @Query("SELECT * FROM works WHERE id = :workId")
    fun observeWorkDetail(workId: Long): Flow<WorkDetailRecord?>

    @Transaction
    @Query("SELECT * FROM editions ORDER BY id DESC")
    fun observeEntries(): Flow<List<LibraryEntry>>

    @Query("SELECT * FROM editions WHERE id = :id")
    suspend fun findEdition(id: Long): Edition?

    @Query("SELECT id FROM editions WHERE workId = :workId AND unit = COALESCE(:unit, '$UNSPECIFIED_UNIT')")
    suspend fun findEditionId(
        workId: Long,
        unit: EditionUnit?,
    ): Long?

    @Query(
        """
        DELETE FROM editions WHERE id = :editionId AND unit = '$UNSPECIFIED_UNIT'
          AND NOT EXISTS (SELECT 1 FROM platform_links WHERE editionId = :editionId)
        """,
    )
    suspend fun deleteEmptyUnspecifiedEdition(editionId: Long)

    @Query("SELECT * FROM platform_links WHERE editionId = :editionId AND url = :url ORDER BY id LIMIT 1")
    suspend fun findLink(
        editionId: Long,
        url: String,
    ): PlatformLink?

    @Query("SELECT * FROM platform_links WHERE editionId = :editionId AND url = :url ORDER BY id")
    suspend fun findLinks(
        editionId: Long,
        url: String,
    ): List<PlatformLink>

    @Query(
        """
        SELECT platform_links.* FROM platform_links
        JOIN editions ON editions.id = platform_links.editionId
        WHERE editions.workId = :workId AND editions.id = :editionId AND platform_links.id = :linkId
        """,
    )
    suspend fun findWorkLink(
        workId: Long,
        editionId: Long,
        linkId: Long,
    ): PlatformLink?

    @Update
    suspend fun updateLink(link: PlatformLink)

    @Query(
        """
        SELECT platform_links.platform FROM platform_links
        JOIN editions ON editions.id = platform_links.editionId
        WHERE editions.workId = :workId AND editions.id = :editionId AND editions.unit != '$UNSPECIFIED_UNIT'
          AND platform_links.id = :linkId
        """,
    )
    suspend fun findPlatformForHoldingRange(
        workId: Long,
        editionId: Long,
        linkId: Long,
    ): String?

    @Query(
        """
        SELECT holding_ranges.* FROM holding_ranges
        JOIN platform_links ON platform_links.id = holding_ranges.platformLinkId
        WHERE platform_links.editionId = :editionId AND platform_links.platform = :platform
        """,
    )
    suspend fun findHoldingRanges(
        editionId: Long,
        platform: String,
    ): List<HoldingRange>

    @Query(
        """
        SELECT MAX(r.endNumber) FROM holding_ranges r
        JOIN platform_links l ON l.id = r.platformLinkId
        WHERE l.editionId = :editionId
        """,
    )
    suspend fun highestHoldingNumber(editionId: Long): Long?

    @Query(
        """
        DELETE FROM holding_ranges
        WHERE id = :rangeId AND platformLinkId = :linkId AND startNumber = :number AND endNumber = :number
        """,
    )
    suspend fun deleteSingleHolding(
        rangeId: Long,
        linkId: Long,
        number: Long,
    ): Int

    @Query("SELECT EXISTS (SELECT 1 FROM holding_ranges WHERE platformLinkId = :linkId)")
    suspend fun hasHoldingRanges(linkId: Long): Boolean

    @Insert
    suspend fun insertWork(work: Work): Long

    @Insert
    suspend fun insertEdition(edition: Edition): Long

    @Insert
    suspend fun insertLink(link: PlatformLink): Long

    @Insert
    suspend fun insertHoldingRange(range: HoldingRange): Long

    @Update
    suspend fun updateHoldingRange(range: HoldingRange)

    @Delete
    suspend fun deleteHoldingRanges(ranges: List<HoldingRange>)
}

@Database(
    entities = [
        Work::class, Edition::class, PlatformLink::class, HoldingRange::class,
        WorkMergeCommit::class, ReadingHistoryEntry::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao

    abstract fun workMergeDao(): WorkMergeDao

    companion object {
        fun create(context: Context): LibraryDatabase =
            Room
                .databaseBuilder(
                    context.applicationContext,
                    LibraryDatabase::class.java,
                    "sekari.db",
                ).build()
    }
}
