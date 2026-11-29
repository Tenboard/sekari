package io.github.sekari.data.repository

import android.util.Log
import androidx.room.withTransaction
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.Edition
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.Work
import io.github.sekari.data.WorkMergeCommit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import javax.inject.Inject

internal class WorkMergeRepositoryImpl @Inject constructor(
    private val database: LibraryDatabase,
    private val covers: CoverStorage,
) : WorkMergeRepository {
    private val library = database.dao()
    private val dao = database.workMergeDao()

    override val works = library.observeWorks()

    override fun savedCoverFile(fileName: String) = covers.savedFileFor(fileName)

    override suspend fun completedWorkId(operationId: String) = dao.commit(operationId)?.keptWorkId

    override suspend fun loadWork(workId: Long): MergeWorkData? =
        database.withTransaction {
            readWorks(listOf(workId)).takeIf { it.snapshot.works.isNotEmpty() }
        }

    override suspend fun pair(
        firstId: Long,
        secondId: Long,
    ): MergePair = database.withTransaction { readPair(firstId, secondId) }

    override suspend fun merge(
        operationId: String,
        pair: MergePair,
        choice: MergeChoice,
    ): Long {
        val discardedCovers = database.withTransaction {
            dao.commit(operationId)?.let { existing ->
                require(
                    existing.keptWorkId == choice.keptWorkId &&
                        setOf(existing.keptWorkId, existing.movedWorkId) == setOf(pair.firstId, pair.secondId),
                ) { "같은 작업 번호의 합치기가 이미 완료됐어요." }
                return@withTransaction emptyList()
            }
            val live = readPair(pair.firstId, pair.secondId)
            require(live == pair) { "작품 내용이 바뀌었어요. 현재 내용을 다시 확인해 주세요." }
            val result = live.merged(choice)
            val kept = result.works.single()
            val moved = live.snapshot.works.single { it.id != kept.id }

            dao.updateEditions(result.editions.changedFrom(live.snapshot.editions, Edition::id))
            dao.updateLinks(result.links.changedFrom(live.snapshot.links, PlatformLink::id))
            val retainedEditions = result.editions.mapTo(hashSetOf(), Edition::id)
            dao.deleteEditions(live.snapshot.editions.filter { it.id !in retainedEditions })
            library.updateWork(kept)
            dao.deleteWork(moved)
            dao.insertCommit(WorkMergeCommit(operationId, kept.id, moved.id))
            live.snapshot.works
                .mapNotNull(Work::coverFileName)
                .distinct()
                .filter { it != kept.coverFileName }
        }
        // File deletion cannot be rolled back. Only collect files after the work changes have committed.
        if (discardedCovers.isNotEmpty()) {
            withContext(NonCancellable + Dispatchers.IO) {
                for (name in discardedCovers) {
                    try {
                        database.withTransaction {
                            if (CoverStorage.isValidFileName(name) && !library.isCoverInUse(name)) covers.deleteSavedCover(name)
                        }
                    } catch (failure: Exception) {
                        Log.w("WorkMerge", "사용하지 않는 표지를 정리하지 못했습니다.", failure)
                    }
                }
            }
        }
        return choice.keptWorkId
    }

    private suspend fun readPair(
        firstId: Long,
        secondId: Long,
    ): MergePair {
        val data = readWorks(listOf(firstId, secondId))
        return MergePair(firstId, secondId, data.snapshot, data.missingCovers)
    }

    private suspend fun readWorks(workIds: List<Long>): MergeWorkData {
        val snapshot = MergeSnapshot(
            works = dao.works(workIds),
            editions = dao.editions(workIds),
            links = dao.links(workIds),
            ranges = dao.ranges(workIds),
        )
        val missingCovers = withContext(Dispatchers.IO) {
            snapshot.works.mapNotNull(Work::coverFileName).filterTo(mutableSetOf()) { covers.savedFileFor(it)?.isFile != true }
        }
        return MergeWorkData(snapshot, missingCovers)
    }
}

private fun <T> List<T>.changedFrom(
    previous: List<T>,
    id: (T) -> Long,
): List<T> {
    val byId = previous.associateBy(id)
    return filter { it != byId[id(it)] }
}
