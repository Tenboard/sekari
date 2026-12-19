package io.github.sekari.domain.usecase

import io.github.sekari.data.EditionUnit
import io.github.sekari.data.LibraryEntry
import io.github.sekari.data.Work
import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.SaveRequest
import io.github.sekari.data.model.WorkInfoEdit
import io.github.sekari.data.repository.LibraryRepository
import kotlinx.coroutines.flow.Flow

internal abstract class ReadOnlyLibraryRepository : LibraryRepository {
    override val works: Flow<List<Work>> get() = error("Unexpected library query")
    override val entries: Flow<List<LibraryEntry>> get() = error("Unexpected edition query")

    override fun observeWorkDetail(workId: Long): Flow<WorkDetailRecord?> = error("Unexpected detail query")

    override suspend fun findMatchingWorks(
        title: String,
        kind: String,
    ): Nothing = error("Unexpected query")

    override suspend fun findWorkCandidates(
        title: String,
        platform: Platform,
        originalUrl: String?,
        verifiedFinalUrl: String?,
    ): Nothing = error("Unexpected query")

    override suspend fun saveNewWork(request: NewWorkRequest): Nothing = error("Unexpected write")

    override suspend fun updateWorkInfo(
        workId: Long,
        edit: WorkInfoEdit,
        replacementCoverFileName: String?,
    ): Nothing = error("Unexpected write")

    override suspend fun addToWork(
        workId: Long,
        request: NewWorkRequest,
    ): Nothing = error("Unexpected write")

    override suspend fun addPlatform(
        workId: Long,
        unit: EditionUnit?,
        platform: Platform,
        rawInput: String,
        range: LongRange?,
    ): Nothing = error("Unexpected write")

    override suspend fun addHoldingRange(
        workId: Long,
        editionId: Long,
        linkId: Long,
        range: LongRange,
    ): Nothing = error("Unexpected write")

    override suspend fun addNextHolding(
        workId: Long,
        editionId: Long,
        linkId: Long,
        number: Long,
    ): Nothing = error("Unexpected write")

    override suspend fun undoNextHolding(
        workId: Long,
        editionId: Long,
        linkId: Long,
        rangeId: Long,
        number: Long,
    ): Nothing = error("Unexpected write")

    override suspend fun addFirstHoldingRange(
        workId: Long,
        editionId: Long,
        linkId: Long,
        range: LongRange,
        unit: EditionUnit?,
    ): Nothing = error("Unexpected write")

    override suspend fun updateHoldingRange(
        workId: Long,
        editionId: Long,
        linkId: Long,
        originalRanges: Map<Long, LongRange>,
        range: LongRange,
        recentRangeId: Long?,
    ): Nothing = error("Unexpected write")

    override suspend fun updatePlatformLink(
        workId: Long,
        editionId: Long,
        linkId: Long,
        expectedUrl: String?,
        rawInput: String,
    ): Nothing = error("Unexpected write")

    override suspend fun save(request: SaveRequest): Nothing = error("Unexpected write")
}
