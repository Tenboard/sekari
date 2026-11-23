package io.github.sekari.domain.usecase

import io.github.sekari.data.EditionDetailRecord
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.HoldingRange
import io.github.sekari.data.PlatformLinkWithRanges
import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.domain.model.LibraryHoldingRange
import io.github.sekari.domain.model.LibraryHoldingUnit
import io.github.sekari.domain.model.LibraryPlatformHolding
import io.github.sekari.domain.model.LibraryUnitHoldings
import io.github.sekari.domain.model.LibraryWorkDetail
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class ObserveWorkDetailUseCase @Inject constructor(
    private val repository: LibraryRepository,
) {
    operator fun invoke(workId: Long): Flow<LibraryWorkDetail?> = repository.observeWorkDetail(workId).map { it?.toDetail() }
}

private fun WorkDetailRecord.toDetail() =
    LibraryWorkDetail(
        summary = work.toCardSummary(),
        authorDisplay = work.authorDisplay,
        unitHoldings = editions.sortedBy { it.edition.id }.map(EditionDetailRecord::toDetail),
    )

private fun EditionDetailRecord.toDetail() =
    LibraryUnitHoldings(
        id = edition.id,
        unit = when (edition.unit) {
            EditionUnit.VOLUME -> LibraryHoldingUnit.VOLUME
            EditionUnit.EPISODE -> LibraryHoldingUnit.EPISODE
            null -> null
        },
        holdingsByPlatform = holdings.sortedBy(PlatformLinkWithRanges::id).groupBy(
            keySelector = PlatformLinkWithRanges::platform,
            valueTransform = PlatformLinkWithRanges::toHolding,
        ),
    )

private fun PlatformLinkWithRanges.toHolding() =
    LibraryPlatformHolding(
        linkId = id,
        originalUrl = url,
        finalUrl = finalUrl,
        ranges = ranges.sortedBy(HoldingRange::startNumber).map { range ->
            LibraryHoldingRange(rangeId = range.id, numbers = range.startNumber..range.endNumber)
        },
    )
