package io.github.sekari.domain.usecase

import io.github.sekari.data.Edition
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.LibraryEntry
import io.github.sekari.data.Work
import io.github.sekari.data.WorkWithEditions
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.SaveRequest
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryEditionUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ObserveLibraryCardsUseCaseTest {
    @Test
    fun emitsEmptyAndUpdatedListsWithSeparateCardsForEachEdition() =
        runBlocking {
            val title = "같은 제목"
            val novel = Work(id = 8, title = title, kind = "LIGHT_NOVEL")
            val comic = Work(id = 3, title = title, kind = "COMIC", coverFileName = "comic-cover.jpg")
            val editions = listOf(
                Edition(id = 15, workId = comic.id, label = "소장판"),
                Edition(id = 12, workId = comic.id, unit = EditionUnit.EPISODE),
                Edition(id = 8, workId = comic.id, unit = EditionUnit.VOLUME),
            )
            val works = listOf(WorkWithEditions(novel, emptyList()), WorkWithEditions(comic, editions))
            val repository = ReadOnlyRepository(flowOf(emptyList(), works))

            val emissions = ObserveLibraryCardsUseCase(repository)().toList()

            val noEdition = LibraryCardSummary(workId = novel.id, title = title, kind = "LIGHT_NOVEL")
            val volume = LibraryCardSummary(
                workId = comic.id,
                title = title,
                kind = "COMIC",
                coverFileName = "comic-cover.jpg",
                editionId = 8,
                editionUnit = LibraryEditionUnit.VOLUME,
                editionLabel = "",
            )
            val episode = volume.copy(editionId = 12, editionUnit = LibraryEditionUnit.EPISODE)
            val legacyEdition = volume.copy(editionId = 15, editionUnit = null, editionLabel = "소장판")
            assertEquals(listOf(emptyList(), listOf(noEdition, volume, episode, legacyEdition)), emissions)
        }

    private class ReadOnlyRepository(
        override val works: Flow<List<WorkWithEditions>>,
    ) : LibraryRepository {
        override val entries: Flow<List<LibraryEntry>> get() = error("Unexpected edition query")

        override suspend fun saveNewWork(request: NewWorkRequest): Nothing = error("Unexpected write")

        override suspend fun save(request: SaveRequest): Nothing = error("Unexpected write")
    }
}
