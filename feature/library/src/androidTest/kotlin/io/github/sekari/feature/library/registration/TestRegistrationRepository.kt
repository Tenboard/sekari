package io.github.sekari.feature.library.registration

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

internal class TestRegistrationRepository(
    private val saveNewWork: suspend (NewWorkRequest) -> Long = { error("이 테스트에서 등록이 호출됐습니다.") },
) : LibraryRepository {
    override val works: Flow<List<Work>> get() = error("이 테스트에서 작품 목록 조회가 호출됐습니다.")
    override val entries: Flow<List<LibraryEntry>> get() = error("이 테스트에서 보유 목록 조회가 호출됐습니다.")

    override fun observeWorkDetail(workId: Long): Flow<WorkDetailRecord?> = error("이 테스트에서 작품 상세 조회가 호출됐습니다.")

    override suspend fun findMatchingWorks(
        title: String,
        kind: String,
    ): List<WorkDetailRecord> = emptyList()

    override suspend fun findWorkCandidates(
        title: String,
        platform: Platform,
        originalUrl: String?,
        verifiedFinalUrl: String?,
    ): List<WorkDetailRecord> = emptyList()

    override suspend fun saveNewWork(request: NewWorkRequest): Long = saveNewWork.invoke(request)

    override suspend fun updateWorkInfo(
        workId: Long,
        edit: WorkInfoEdit,
        replacementCoverFileName: String?,
    ): Nothing = error("이 테스트에서 작품 정보 수정이 호출됐습니다.")

    override suspend fun addToWork(
        workId: Long,
        request: NewWorkRequest,
    ): Nothing = error("이 테스트에서 기존 작품 추가가 호출됐습니다.")

    override suspend fun addPlatform(
        workId: Long,
        unit: EditionUnit?,
        platform: Platform,
        rawInput: String,
        range: LongRange?,
    ): Nothing = error("이 테스트에서 플랫폼 추가가 호출됐습니다.")

    override suspend fun addHoldingRange(
        workId: Long,
        editionId: Long,
        linkId: Long,
        range: LongRange,
    ): Nothing = error("이 테스트에서 보유 범위 추가가 호출됐습니다.")

    override suspend fun addNextHolding(
        workId: Long,
        editionId: Long,
        linkId: Long,
        number: Long,
    ): Nothing = error("이 테스트에서 다음 번호 추가가 호출됐습니다.")

    override suspend fun undoNextHolding(
        workId: Long,
        editionId: Long,
        linkId: Long,
        rangeId: Long,
        number: Long,
    ): Nothing = error("이 테스트에서 다음 번호 추가 취소가 호출됐습니다.")

    override suspend fun addFirstHoldingRange(
        workId: Long,
        editionId: Long,
        linkId: Long,
        range: LongRange,
        unit: EditionUnit?,
    ): Nothing = error("이 테스트에서 첫 보유 범위 추가가 호출됐습니다.")

    override suspend fun updateHoldingRange(
        workId: Long,
        editionId: Long,
        linkId: Long,
        originalRanges: Map<Long, LongRange>,
        range: LongRange,
        recentRangeId: Long?,
    ): Nothing = error("이 테스트에서 보유 범위 수정이 호출됐습니다.")

    override suspend fun updatePlatformLink(
        workId: Long,
        editionId: Long,
        linkId: Long,
        expectedUrl: String?,
        rawInput: String,
    ): Nothing = error("이 테스트에서 플랫폼 링크 수정이 호출됐습니다.")

    override suspend fun save(request: SaveRequest): Nothing = error("이 테스트에서 저장이 호출됐습니다.")
}
