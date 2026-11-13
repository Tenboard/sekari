package io.github.sekari.data.repository

import androidx.room.withTransaction
import io.github.sekari.data.Edition
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.LibraryEntry
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.Work
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.SaveRequest
import io.github.sekari.data.model.SaveResult
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import io.github.sekari.data.validation.WebUrl
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

internal class LibraryRepositoryImpl @Inject constructor(
    private val database: LibraryDatabase,
) : LibraryRepository {
    private val dao = database.dao()
    override val entries: Flow<List<LibraryEntry>> = dao.observeEntries()

    override suspend fun save(request: SaveRequest): SaveResult {
        require(
            request.url.length <= MAX_SHARE_LENGTH && (request.url.isEmpty() || WebUrl.isValid(request.url)),
        ) { "올바른 http 또는 https URL을 입력해 주세요." }
        require(request.existingEditionId == null || request.url.isNotEmpty()) { "기존 작품·판본에 추가할 URL을 입력해 주세요." }
        require(request.rawInput.length <= MAX_SHARE_LENGTH) { "공유 원문이 너무 깁니다." }
        require(request.titleCandidate == null || request.titleCandidate.length <= MAX_SHARE_LENGTH)
        require(request.contributors == null || request.contributors.length <= MAX_SHARE_LENGTH)
        require(request.externalId == null || request.externalId.length <= MAX_SHARE_LENGTH)
        Platform.valueOf(request.platform)
        request.platformSource?.let { ValueSource.valueOf(it) }
        ValueSource.valueOf(request.urlSource)
        if (request.existingEditionId == null) {
            require(request.title.isNotBlank() && request.title.length <= 500) { "제목은 1~500자로 입력해 주세요." }
            require(request.kind in setOf("COMIC", "LIGHT_NOVEL", "UNKNOWN")) { "작품 종류를 확인해 주세요." }
            require(request.editionLabel.length <= 200) { "판본 이름은 200자 이내로 입력해 주세요." }
        }
        return database.withTransaction {
            val editionId =
                request.existingEditionId?.also {
                    requireNotNull(dao.findEdition(it)) { "선택한 작품이 더 이상 존재하지 않습니다." }
                } ?: run {
                    val workId = dao.insertWork(Work(title = request.title.trim(), kind = request.kind))
                    dao.insertEdition(Edition(workId = workId, label = request.editionLabel.trim()))
                }
            if (request.url.isNotEmpty()) {
                if (dao.findLink(editionId, request.url) != null) {
                    return@withTransaction SaveResult.Duplicate(editionId)
                }
                dao.insertLink(
                    PlatformLink(
                        editionId = editionId,
                        platform = request.platform,
                        url = request.url,
                        rawInput = request.rawInput,
                        titleCandidate = request.titleCandidate,
                        platformSource = request.platformSource,
                        externalId = request.externalId,
                        contributors = request.contributors,
                        urlSource = request.urlSource,
                    ),
                )
            }
            SaveResult.Saved(editionId)
        }
    }
}
