package io.github.sekari.domain.usecase

import io.github.sekari.data.Work
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.domain.model.LibraryCardSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class ObserveLibraryCardsUseCase @Inject constructor(
    private val repository: LibraryRepository,
) {
    operator fun invoke(): Flow<List<LibraryCardSummary>> = repository.works.map { works -> works.map(Work::toCardSummary) }
}

internal fun Work.toCardSummary(): LibraryCardSummary =
    LibraryCardSummary(
        workId = id,
        title = title,
        kind = kind,
        coverFileName = coverFileName,
    )
