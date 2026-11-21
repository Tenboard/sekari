package io.github.sekari.domain.usecase

import io.github.sekari.data.Edition
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.Work
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryEditionUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class ObserveLibraryCardsUseCase @Inject constructor(
    private val repository: LibraryRepository,
) {
    operator fun invoke(): Flow<List<LibraryCardSummary>> =
        repository.works.map { works ->
            works.flatMap { (work, editions) ->
                editions
                    .sortedBy(Edition::id)
                    .map { edition -> work.toCardSummary(edition) }
                    .ifEmpty { listOf(work.toCardSummary(null)) }
            }
        }
}

internal fun Work.toCardSummary(edition: Edition? = null): LibraryCardSummary =
    LibraryCardSummary(
        workId = id,
        title = title,
        kind = kind,
        coverFileName = coverFileName,
        editionId = edition?.id,
        editionUnit = edition?.unit?.toLibraryUnit(),
        editionLabel = edition?.label,
    )

internal fun EditionUnit.toLibraryUnit(): LibraryEditionUnit =
    when (this) {
        EditionUnit.VOLUME -> LibraryEditionUnit.VOLUME
        EditionUnit.EPISODE -> LibraryEditionUnit.EPISODE
    }
