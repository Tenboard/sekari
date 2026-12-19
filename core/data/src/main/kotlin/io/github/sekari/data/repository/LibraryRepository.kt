package io.github.sekari.data.repository

import io.github.sekari.data.EditionUnit
import io.github.sekari.data.LibraryEntry
import io.github.sekari.data.Work
import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.data.model.FirstHoldingRangeSaved
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.SaveRequest
import io.github.sekari.data.model.SaveResult
import io.github.sekari.data.model.WorkInfoEdit
import kotlinx.coroutines.flow.Flow

interface LibraryRepository {
    val works: Flow<List<Work>>
    val entries: Flow<List<LibraryEntry>>

    fun observeWorkDetail(workId: Long): Flow<WorkDetailRecord?>

    suspend fun findMatchingWorks(
        title: String,
        kind: String,
    ): List<WorkDetailRecord>

    /** Matches exact platform URLs before title; [verifiedFinalUrl] must come from a verified lookup. */
    suspend fun findWorkCandidates(
        title: String,
        platform: Platform = Platform.UNKNOWN,
        originalUrl: String? = null,
        verifiedFinalUrl: String? = null,
    ): List<WorkDetailRecord>

    suspend fun saveNewWork(request: NewWorkRequest): Long

    /** Returns the replaced cover file name if no work references it after this edit. */
    suspend fun updateWorkInfo(
        workId: Long,
        edit: WorkInfoEdit,
        replacementCoverFileName: String? = null,
    ): String?

    suspend fun addToWork(
        workId: Long,
        request: NewWorkRequest,
    ): Long

    suspend fun addHoldingRange(
        workId: Long,
        editionId: Long,
        linkId: Long,
        range: LongRange,
    ): Long

    suspend fun addNextHolding(
        workId: Long,
        editionId: Long,
        linkId: Long,
        number: Long,
    ): Long

    suspend fun undoNextHolding(
        workId: Long,
        editionId: Long,
        linkId: Long,
        rangeId: Long,
        number: Long,
    )

    suspend fun addFirstHoldingRange(
        workId: Long,
        editionId: Long,
        linkId: Long,
        range: LongRange,
        unit: EditionUnit?,
    ): FirstHoldingRangeSaved

    suspend fun updateHoldingRange(
        workId: Long,
        editionId: Long,
        linkId: Long,
        originalRanges: Map<Long, LongRange>,
        range: LongRange,
        recentRangeId: Long? = null,
    )

    suspend fun addPlatform(
        workId: Long,
        unit: EditionUnit?,
        platform: Platform,
        rawInput: String,
        range: LongRange?,
    ): Long?

    suspend fun updatePlatformLink(
        workId: Long,
        editionId: Long,
        linkId: Long,
        expectedUrl: String?,
        rawInput: String,
    )

    suspend fun save(request: SaveRequest): SaveResult
}
