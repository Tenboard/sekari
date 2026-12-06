package io.github.sekari.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update

// Written with the merge so a retried or restored request can identify its committed result.
@Entity(tableName = "work_merge_commits")
data class WorkMergeCommit(
    @PrimaryKey val operationId: String,
    val keptWorkId: Long,
    val movedWorkId: Long,
)

@Dao
interface WorkMergeDao {
    @Query("SELECT * FROM works WHERE id IN (:ids) ORDER BY id")
    suspend fun works(ids: List<Long>): List<Work>

    @Query("SELECT * FROM editions WHERE workId IN (:ids) ORDER BY id")
    suspend fun editions(ids: List<Long>): List<Edition>

    @Query(
        """
        SELECT l.* FROM platform_links l JOIN editions e ON e.id = l.editionId
        WHERE e.workId IN (:workIds) ORDER BY l.id
    """,
    )
    suspend fun links(workIds: List<Long>): List<PlatformLink>

    @Query(
        """
        SELECT r.* FROM holding_ranges r JOIN platform_links l ON l.id = r.platformLinkId
        JOIN editions e ON e.id = l.editionId WHERE e.workId IN (:workIds) ORDER BY r.id
    """,
    )
    suspend fun ranges(workIds: List<Long>): List<HoldingRange>

    @Update
    suspend fun updateEditions(editions: List<Edition>)

    @Update
    suspend fun updateLinks(links: List<PlatformLink>)

    @Delete
    suspend fun deleteEditions(editions: List<Edition>)

    @Delete
    suspend fun deleteWork(work: Work)

    @Query("SELECT * FROM work_merge_commits WHERE operationId = :operationId")
    suspend fun commit(operationId: String): WorkMergeCommit?

    @Query(
        """
        WITH RECURSIVE successors(id) AS (
            SELECT keptWorkId FROM work_merge_commits WHERE movedWorkId = :movedWorkId
            UNION
            SELECT c.keptWorkId FROM work_merge_commits c JOIN successors s ON c.movedWorkId = s.id
        )
        SELECT w.* FROM works w JOIN successors s ON w.id = s.id
        """,
    )
    suspend fun findMergedWork(movedWorkId: Long): Work?

    @Insert
    suspend fun insertCommit(commit: WorkMergeCommit)
}
