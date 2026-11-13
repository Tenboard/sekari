package io.github.sekari.data

import androidx.room.withTransaction
import io.github.sekari.domain.Platform
import io.github.sekari.domain.ValueSource
import io.github.sekari.domain.WebUrl
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

data class SaveRequest(
    val existingEditionId: Long? = null,
    val title: String,
    val kind: String,
    val editionLabel: String,
    val url: String,
    val platform: String,
    val rawInput: String,
    val titleCandidate: String? = null,
    val platformSource: String? = null,
    val externalId: String? = null,
    val contributors: String? = null,
    val urlSource: String = ValueSource.USER.name,
)

sealed interface SaveResult {
    data class Saved(
        val editionId: Long,
    ) : SaveResult

    data class Duplicate(
        val editionId: Long,
    ) : SaveResult
}

@Singleton
class LibraryRepository
    @Inject
    constructor(
        private val database: LibraryDatabase,
    ) {
        private val dao = database.dao()
        val entries: Flow<List<LibraryEntry>> = dao.observeEntries()

        suspend fun save(request: SaveRequest): SaveResult {
            require(
                request.url.length <= 16_000 && (request.url.isEmpty() || WebUrl.isValid(request.url)),
            ) { "올바른 http 또는 https URL을 입력해 주세요." }
            require(request.existingEditionId == null || request.url.isNotEmpty()) { "기존 작품·판본에 추가할 URL을 입력해 주세요." }
            require(request.rawInput.length <= 16_000) { "공유 원문이 너무 깁니다." }
            require(request.titleCandidate == null || request.titleCandidate.length <= 16_000)
            require(request.contributors == null || request.contributors.length <= 16_000)
            require(request.externalId == null || request.externalId.length <= 16_000)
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
