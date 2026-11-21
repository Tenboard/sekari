package io.github.sekari.domain.usecase

import io.github.sekari.data.Work
import io.github.sekari.domain.model.LibraryCardSummary
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ObserveLibraryCardsUseCaseTest {
    @Test
    fun keepsWorksWithTheSameTitleAndKindAsSeparateCardsInRepositoryOrder() =
        runBlocking {
            val title = "같은 제목"
            val older = Work(id = 3, title = title, kind = "COMIC", coverFileName = "comic-cover.jpg")
            val newer = Work(id = 8, title = title, kind = "COMIC")
            val repository = object : ReadOnlyLibraryRepository() {
                override val works = flowOf(emptyList(), listOf(older), listOf(newer, older))
            }

            val emissions = ObserveLibraryCardsUseCase(repository)().toList()

            val olderCard = LibraryCardSummary(older.id, title, "COMIC", "comic-cover.jpg")
            val newerCard = LibraryCardSummary(newer.id, title, "COMIC")
            assertEquals(listOf(emptyList(), listOf(olderCard), listOf(newerCard, olderCard)), emissions)
        }
}
