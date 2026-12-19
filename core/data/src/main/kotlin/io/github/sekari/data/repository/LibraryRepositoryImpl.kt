package io.github.sekari.data.repository

import androidx.room.withTransaction
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.Edition
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.HoldingRange
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.LibraryEntry
import io.github.sekari.data.PlatformLink
import io.github.sekari.data.Work
import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.data.metadata.MetadataUrlPolicy
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.FirstHoldingRangeSaved
import io.github.sekari.data.model.MAX_WORK_TITLE_LENGTH
import io.github.sekari.data.model.NewWorkItem
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.ParsedShare
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.SaveRequest
import io.github.sekari.data.model.SaveResult
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.model.WorkFieldEdit
import io.github.sekari.data.model.WorkInfoEdit
import io.github.sekari.data.share.parseShareInput
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import io.github.sekari.data.validation.WebUrl
import io.github.sekari.data.validation.platformFromHost
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

internal class LibraryRepositoryImpl @Inject constructor(
    private val database: LibraryDatabase,
) : LibraryRepository {
    private val dao = database.dao()
    override val works: Flow<List<Work>> = dao.observeWorks()
    override val entries: Flow<List<LibraryEntry>> = dao.observeEntries()

    override fun observeWorkDetail(workId: Long): Flow<WorkDetailRecord?> = dao.observeWorkDetail(workId)

    override suspend fun findMatchingWorks(
        title: String,
        kind: String,
    ): List<WorkDetailRecord> = dao.findMatchingWorks(title.trim(), kind)

    override suspend fun findWorkCandidates(
        title: String,
        platform: Platform,
        originalUrl: String?,
        verifiedFinalUrl: String?,
    ): List<WorkDetailRecord> =
        database.withTransaction {
            val urls = listOfNotNull(originalUrl, verifiedFinalUrl).filter(String::isNotBlank).distinct()
            if (platform != Platform.UNKNOWN && urls.isNotEmpty()) {
                val matches = dao.findWorksByLinks(platform.name, urls)
                if (matches.isNotEmpty()) return@withTransaction matches
            }
            val trimmedTitle = title.trim()
            if (trimmedTitle.isEmpty()) emptyList() else dao.findWorksByTitle(trimmedTitle)
        }

    override suspend fun saveNewWork(request: NewWorkRequest): Long =
        database.withTransaction {
            validateNewWork(request.title, request.kind, request.authorDisplay)
            require(request.coverFileName == null || CoverStorage.isValidFileName(request.coverFileName)) { "올바르지 않은 표지 파일 이름입니다." }
            val workId = dao.insertWork(
                Work(
                    title = request.title.trim(),
                    kind = request.kind,
                    authorDisplay = request.authorDisplay?.takeIf(String::isNotBlank),
                    coverFileName = request.coverFileName,
                ),
            )
            for ((unit, items) in request.items.groupBy(NewWorkItem::unit)) {
                saveEdition(workId, unit, items, request.resolvedShortLinkPlatforms)
            }
            workId
        }

    override suspend fun updateWorkInfo(
        workId: Long,
        edit: WorkInfoEdit,
        replacementCoverFileName: String?,
    ): String? =
        database.withTransaction {
            require(replacementCoverFileName == null || CoverStorage.isValidFileName(replacementCoverFileName)) { "올바르지 않은 표지 파일 이름입니다." }
            val work = requireNotNull(dao.findWork(workId)) { "수정할 작품을 찾을 수 없어요." }
            val title = edit.title.mergeWith(work.title, "제목이")
            val authorDisplay = edit.authorDisplay.mergeWith(work.authorDisplay, "작가 표시가")
            val kind = edit.kind.mergeWith(work.kind, "작품 종류가")
            validateWork(title, kind, authorDisplay)
            val coverEdit = replacementCoverFileName?.let { WorkFieldEdit(edit.originalCoverFileName, it) }
            dao.updateWork(
                work.copy(
                    title = if (edit.title == null) work.title else title.trim(),
                    authorDisplay = if (edit.authorDisplay == null) work.authorDisplay else authorDisplay?.takeIf(String::isNotBlank),
                    kind = kind,
                    coverFileName = coverEdit.mergeWith(work.coverFileName, "대표 표지가"),
                ),
            )
            work.coverFileName?.takeIf { previous ->
                replacementCoverFileName != null && previous != replacementCoverFileName &&
                    CoverStorage.isValidFileName(previous) && !dao.isCoverInUse(previous)
            }
        }

    override suspend fun addToWork(
        workId: Long,
        request: NewWorkRequest,
    ): Long =
        database.withTransaction {
            validateWork(request.title, request.kind)
            require(request.canAddToExistingWork) {
                "기존 작품에 추가하려면 항목을 입력하고 각 항목에서 권 또는 화를 선택해 주세요."
            }
            val work = dao.findWork(workId)
            require(work != null && work.title == request.title.trim() && work.kind == request.kind) {
                "선택한 작품이 바뀌었어요. 서재의 작품을 다시 확인해 주세요."
            }
            for ((unit, items) in request.items.groupBy { checkNotNull(it.unit) }) {
                saveEdition(workId, unit, items, request.resolvedShortLinkPlatforms, dao.findEditionId(workId, unit))
            }
            workId
        }

    override suspend fun addHoldingRange(
        workId: Long,
        editionId: Long,
        linkId: Long,
        range: LongRange,
    ): Long =
        database.withTransaction {
            val platform = requireNotNull(dao.findPlatformForHoldingRange(workId, editionId, linkId)) {
                "보유 범위를 추가할 단위와 플랫폼 항목을 다시 확인해 주세요."
            }
            val holding = HoldingRange(platformLinkId = linkId, startNumber = range.first, endNumber = range.last)
            requireNoOverlap(dao.findHoldingRanges(editionId, platform), listOf(range))
            dao.insertHoldingRange(holding)
        }

    override suspend fun addNextHolding(
        workId: Long,
        editionId: Long,
        linkId: Long,
        number: Long,
    ): Long =
        database.withTransaction {
            requireNotNull(dao.findPlatformForHoldingRange(workId, editionId, linkId)) {
                "보유 범위를 추가할 단위와 플랫폼 항목을 다시 확인해 주세요."
            }
            // The number must still be the one confirmed, even if another platform was updated.
            require(number > 0 && (dao.highestHoldingNumber(editionId) ?: 0L) == number - 1) {
                "보유 범위가 바뀌었어요. 추가할 번호를 다시 확인해 주세요."
            }
            dao.insertHoldingRange(HoldingRange(platformLinkId = linkId, startNumber = number, endNumber = number))
        }

    override suspend fun undoNextHolding(
        workId: Long,
        editionId: Long,
        linkId: Long,
        rangeId: Long,
        number: Long,
    ) {
        database.withTransaction {
            require(
                dao.findPlatformForHoldingRange(workId, editionId, linkId) != null &&
                    dao.deleteSingleHolding(rangeId, linkId, number) == 1,
            ) { "보유 범위가 바뀌어 추가를 취소할 수 없어요." }
        }
    }

    override suspend fun addFirstHoldingRange(
        workId: Long,
        editionId: Long,
        linkId: Long,
        range: LongRange,
        unit: EditionUnit?,
    ): FirstHoldingRangeSaved =
        database.withTransaction {
            val link = requireNotNull(dao.findWorkLink(workId, editionId, linkId)) {
                "플랫폼 항목이 바뀌었어요. 다시 선택해 주세요."
            }
            require(!dao.hasHoldingRanges(linkId)) { "이미 보유 범위가 추가됐어요. 수정할 범위를 다시 선택해 주세요." }
            val holding = HoldingRange(platformLinkId = linkId, startNumber = range.first, endNumber = range.last)
            val sourceUnit = checkNotNull(dao.findEdition(editionId)).unit
            val destinationId = if (sourceUnit == null) {
                val destinationUnit = requireNotNull(unit) { "권 또는 화를 선택해 주세요." }
                dao.findEditionId(workId, destinationUnit) ?: dao.insertEdition(Edition(workId = workId, unit = destinationUnit))
            } else {
                require(unit == null) { "보유 단위가 바뀌었어요. 플랫폼 항목을 다시 선택해 주세요." }
                editionId
            }

            requireNoOverlap(dao.findHoldingRanges(destinationId, link.platform), listOf(range))
            if (destinationId != editionId) {
                dao.updateLink(link.copy(editionId = destinationId))
                dao.deleteEmptyUnspecifiedEdition(editionId)
            }
            val rangeId = dao.insertHoldingRange(holding)
            FirstHoldingRangeSaved(destinationId, rangeId)
        }

    override suspend fun updateHoldingRange(
        workId: Long,
        editionId: Long,
        linkId: Long,
        originalRanges: Map<Long, LongRange>,
        range: LongRange,
        recentRangeId: Long?,
    ) {
        database.withTransaction {
            val platform = requireNotNull(dao.findPlatformForHoldingRange(workId, editionId, linkId)) {
                "수정할 단위와 플랫폼 항목을 다시 확인해 주세요."
            }
            val (selected, others) = dao.findHoldingRanges(editionId, platform).partition { it.id in originalRanges }
            val matchesOriginal = selected.isNotEmpty() && selected.size == originalRanges.size && selected.all {
                it.platformLinkId == linkId && originalRanges[it.id] == it.startNumber..it.endNumber
            }
            require(matchesOriginal) { "선택한 보유 범위가 바뀌었어요. 다시 선택해 주세요." }

            val ordered = selected.sortedWith(compareBy(HoldingRange::startNumber, HoldingRange::id))
            val first = ordered.first()
            val remaining = ordered.drop(1)
            val replacement = first.copy(startNumber = range.first, endNumber = range.last)
            var end = first.endNumber
            for (next in remaining) {
                require(next.startNumber - 1 <= end) { "연속된 보유 범위만 함께 수정할 수 있어요." }
                end = maxOf(end, next.endNumber)
            }
            val sameGroup = if (selected.any { it.id == recentRangeId }) {
                selected.size == 1
            } else {
                others.none {
                    it.platformLinkId == linkId && it.id != recentRangeId &&
                        it.endNumber >= first.startNumber - 1 && it.startNumber - 1 <= end
                }
            }
            require(sameGroup) { "보유 범위 묶음이 바뀌었어요. 다시 선택해 주세요." }
            if (range == first.startNumber..end) return@withTransaction
            requireNoOverlap(others, listOf(range))
            dao.updateHoldingRange(replacement)
            if (remaining.isNotEmpty()) dao.deleteHoldingRanges(remaining)
        }
    }

    override suspend fun addPlatform(
        workId: Long,
        unit: EditionUnit?,
        platform: Platform,
        rawInput: String,
        range: LongRange?,
    ): Long? =
        database.withTransaction {
            val editionId = dao.findEditionId(workId, unit) ?: run {
                requireNotNull(unit) { "권 또는 화를 선택해 주세요." }
                requireNotNull(dao.findWork(workId)) { "플랫폼을 추가할 작품을 다시 확인해 주세요." }
                dao.insertEdition(Edition(workId = workId, unit = unit))
            }
            val item = NewWorkItem(platform = platform, unit = unit, rawInput = rawInput, ranges = listOfNotNull(range))
            val link = item.toPlatformLink(editionId, emptyMap())
            require(link.url == null || dao.findLink(editionId, link.url) == null) { "같은 단위에 이미 등록된 링크예요." }
            if (range != null) requireNoOverlap(dao.findHoldingRanges(editionId, platform.name), item.ranges)
            val linkId = dao.insertLink(link)
            range?.let { dao.insertHoldingRange(HoldingRange(platformLinkId = linkId, startNumber = it.first, endNumber = it.last)) }
        }

    override suspend fun updatePlatformLink(
        workId: Long,
        editionId: Long,
        linkId: Long,
        expectedUrl: String?,
        rawInput: String,
    ) {
        database.withTransaction {
            val current = requireNotNull(dao.findWorkLink(workId, editionId, linkId)) { "수정할 플랫폼 항목을 다시 선택해 주세요." }
            require(current.url == expectedUrl) { "기존 링크가 바뀌었어요. 다시 확인해 주세요." }

            val parsed = parseShareInput(rawInput)
            val url = requireNotNull(parsed.originalUrl) { "공유 내용에 올바른 http 또는 https 링크 하나를 입력해 주세요." }
            if (url == current.url) return@withTransaction

            val replacement = parsed.toPlatformLink(editionId, Platform.valueOf(current.platform))
            require(dao.findLink(editionId, url) == null) { "같은 단위에 이미 등록된 링크예요." }
            dao.updateLink(replacement.copy(id = current.id))
        }
    }

    private fun requireNoOverlap(
        existing: List<HoldingRange>,
        ranges: List<LongRange>,
    ) {
        require(existing.none { saved -> ranges.any(saved::overlaps) }) {
            "같은 플랫폼의 기존 보유 범위와 겹쳐요."
        }
    }

    private suspend fun saveEdition(
        workId: Long,
        unit: EditionUnit?,
        items: List<NewWorkItem>,
        resolvedShortLinkPlatforms: Map<String, Platform>,
        existingEditionId: Long? = null,
    ) {
        for ((platform, platformItems) in items.groupBy(NewWorkItem::platform)) {
            val ranges = platformItems.flatMap(NewWorkItem::ranges).sortedBy(LongRange::first)
            require(ranges.zipWithNext().none { (left, right) -> left.last >= right.first }) { "같은 플랫폼에서 같은 단위의 범위가 겹쳐요." }
            if (existingEditionId != null && ranges.isNotEmpty()) {
                requireNoOverlap(dao.findHoldingRanges(existingEditionId, platform.name), ranges)
            }
        }
        val editionId = existingEditionId ?: dao.insertEdition(Edition(workId = workId, unit = unit))
        val urls = mutableSetOf<String>()
        for (item in items) {
            val link = item.toPlatformLink(editionId, resolvedShortLinkPlatforms)
            require(link.url == null || urls.add(link.url)) { "같은 단위에 같은 링크가 있어요. 보유 범위는 한 항목에 추가해 주세요." }
            val existingLinks = if (existingEditionId != null && link.url != null) dao.findLinks(editionId, link.url) else emptyList()
            val linkId = if (existingLinks.isNotEmpty()) {
                val matches = existingLinks.filter { it.platform == link.platform }
                require(matches.isNotEmpty()) { "기존 링크의 플랫폼과 선택한 플랫폼이 달라요." }
                require(item.ranges.isNotEmpty()) { "같은 단위에 이미 등록된 링크예요." }
                requireNotNull(matches.singleOrNull()) {
                    "같은 주소의 플랫폼 항목이 여러 개예요. 작품 상세에서 항목을 골라 범위를 추가해 주세요."
                }.id
            } else {
                dao.insertLink(link)
            }
            insertHoldingRanges(linkId, item.ranges)
        }
    }

    private suspend fun insertHoldingRanges(
        linkId: Long,
        ranges: List<LongRange>,
    ) {
        for (range in ranges) {
            dao.insertHoldingRange(HoldingRange(platformLinkId = linkId, startNumber = range.first, endNumber = range.last))
        }
    }

    override suspend fun save(request: SaveRequest): SaveResult {
        require(
            request.url.length <= MAX_SHARE_LENGTH && (request.url.isEmpty() || WebUrl.isValid(request.url)),
        ) { "올바른 http 또는 https URL을 입력해 주세요." }
        require(request.existingEditionId == null || request.url.isNotEmpty()) { "기존 작품에 추가할 URL을 입력해 주세요." }
        require(request.rawInput.length <= MAX_SHARE_LENGTH) { "공유 원문이 너무 깁니다." }
        require(request.titleCandidate == null || request.titleCandidate.length <= MAX_SHARE_LENGTH)
        require(request.contributors == null || request.contributors.length <= MAX_SHARE_LENGTH)
        require(request.externalId == null || request.externalId.length <= MAX_SHARE_LENGTH)
        Platform.valueOf(request.platform)
        request.platformSource?.let { ValueSource.valueOf(it) }
        ValueSource.valueOf(request.urlSource)
        if (request.existingEditionId == null) {
            validateNewWork(request.title, request.kind)
        }
        return database.withTransaction {
            val editionId =
                request.existingEditionId?.also {
                    requireNotNull(dao.findEdition(it)) { "선택한 작품이 더 이상 존재하지 않습니다." }
                } ?: run {
                    val workId = dao.insertWork(Work(title = request.title.trim(), kind = request.kind))
                    dao.insertEdition(Edition(workId = workId))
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

private fun <T> WorkFieldEdit<T>?.mergeWith(
    current: T,
    subject: String,
): T {
    if (this == null) return current
    require(current == original || current == updated) { "$subject 다른 곳에서 변경됐어요. 수정 창을 다시 열어 확인해 주세요." }
    return updated
}

private fun validateNewWork(
    title: String,
    kind: String,
    authorDisplay: String? = null,
) {
    validateWork(title, kind, authorDisplay)
    require(kind != "UNKNOWN") { "작품 종류를 선택해 주세요." }
}

private fun validateWork(
    title: String,
    kind: String,
    authorDisplay: String? = null,
) {
    require(title.isNotBlank() && title.length <= MAX_WORK_TITLE_LENGTH) { "제목은 1~${MAX_WORK_TITLE_LENGTH}자로 입력해 주세요." }
    require(kind in setOf("COMIC", "LIGHT_NOVEL", "UNKNOWN")) { "작품 종류를 확인해 주세요." }
    require(authorDisplay == null || authorDisplay.length <= MAX_SHARE_LENGTH) { "작가 표시가 너무 깁니다." }
}

internal fun NewWorkItem.toPlatformLink(
    editionId: Long,
    resolvedShortLinkPlatforms: Map<String, Platform>,
): PlatformLink {
    val parsed = parseShareInput(rawInput)
    val url = parsed.originalUrl
    require(parsed.error == null) { "공유 내용에 올바른 http 또는 https 링크 하나를 입력해 주세요." }
    require(platform != Platform.UNKNOWN) { "플랫폼을 선택해 주세요." }
    require(url != null || ranges.isNotEmpty()) { "링크나 보유 범위를 입력해 주세요." }
    require(unit != null || ranges.isEmpty()) { "권 또는 화를 선택해 주세요." }

    val verified = metadata?.takeIf { result ->
        parsed.canFetchMetadata && result.originalUrl == url && result.resolvedPlatform != Platform.UNKNOWN &&
            MetadataUrlPolicy.validate(result.finalUrl) == null &&
            WebUrl.parseOrNull(result.finalUrl)?.host?.let(::platformFromHost) == result.resolvedPlatform
    }
    val resolvedPlatform = resolvedShortLinkPlatforms[url]?.takeIf { url != null && MetadataUrlPolicy.isNaverShortLinkHost(url) }
    return parsed.toPlatformLink(editionId, platform, verified, resolvedPlatform, urlSource)
}

private fun ParsedShare.toPlatformLink(
    editionId: Long,
    platform: Platform,
    verified: WorkMetadataResult? = null,
    resolvedPlatform: Platform? = null,
    urlSource: ValueSource? = null,
): PlatformLink {
    require(platform == Platform.UNKNOWN || urlPlatform == Platform.UNKNOWN || urlPlatform == platform) { "선택한 플랫폼과 링크가 달라요." }
    require(verified == null || verified.resolvedPlatform == platform) { "선택한 플랫폼과 최종 링크의 플랫폼이 달라요." }
    require(resolvedPlatform == null || resolvedPlatform == platform) { "선택한 플랫폼과 확인된 단축 링크의 플랫폼이 달라요." }
    val platformSource = when {
        platform == Platform.UNKNOWN -> null
        urlPlatform == platform -> ValueSource.URL
        verified != null || resolvedPlatform != null -> ValueSource.HTML
        sharedPlatformHint == platform -> ValueSource.SHARED_TEXT
        else -> ValueSource.USER
    }
    return PlatformLink(
        editionId = editionId,
        platform = platform.name,
        url = originalUrl,
        rawInput = rawText.takeIf { originalUrl != null },
        titleCandidate = candidates.title?.value,
        platformSource = platformSource?.name,
        externalId = verified
            ?.metadata
            ?.contentId
            ?.takeIf { it.source == ValueSource.HTML && it.value.length <= MAX_SHARE_LENGTH }
            ?.value,
        contributors = candidates.authorDisplay?.value,
        urlSource = when {
            originalUrl == null -> null
            urlSource != null -> urlSource.name
            rawText.trim() == originalUrl -> ValueSource.USER.name
            else -> ValueSource.SHARED_TEXT.name
        },
        finalUrl = verified?.finalUrl,
    )
}
