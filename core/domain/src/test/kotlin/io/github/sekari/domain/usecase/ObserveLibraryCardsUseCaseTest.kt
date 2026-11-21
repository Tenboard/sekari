package io.github.sekari.domain.usecase

import io.github.sekari.data.Edition
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.Work
import io.github.sekari.data.WorkWithEditions
import io.github.sekari.domain.model.LibraryCardSummary
import io.github.sekari.domain.model.LibraryEditionUnit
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
            val storedWorks = listOf(WorkWithEditions(novel, emptyList()), WorkWithEditions(comic, editions))
            val repository = object : ReadOnlyLibraryRepository() {
                override val works = flowOf(emptyList(), storedWorks)
            }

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
            assertEquals(listOf(null, "단행본", "연재", null), emissions.last().map(LibraryCardSummary::unitLabel))
        }
}
