package io.github.sekari.feature.library

import android.database.sqlite.SQLiteException
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.Work
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.repository.InMemoryLibrary
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.domain.usecase.ObserveLibraryCardsUseCase
import io.github.sekari.feature.library.registration.TestCoverRepository
import io.github.sekari.ui.theme.SekariTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class LibraryRefreshTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun pullingAfterInitialFailureReadsRoomAgainAndKeepsFollowingChangesWithTheSameQuery() =
        runBlocking {
            InMemoryLibrary(compose.activity).use { library ->
                val repository = library.repository
                val id = repository.saveNewWork(NewWorkRequest(title = "별의 노래", kind = "COMIC"))
                val other = repository.saveNewWork(NewWorkRequest(title = "푸른 바다", kind = "COMIC"))
                val retry = CompletableDeferred<Unit>()
                var reads = 0
                val works = flow {
                    if (++reads == 1) throw SQLiteException("Initial read failed")
                    retry.await()
                    emitAll(repository.works)
                }
                withShelf(repository, works, search = "별") { model ->
                    val query = compose.onNode(hasSetTextAction())
                    query.performImeAction()
                    compose.onNodeWithText("다시 불러오기").assertIsDisplayed()
                    val grid = compose.onNodeWithTag("libraryGrid")
                    grid.performTouchInput { swipeDown() }
                    compose.onNodeWithContentDescription("서재 불러오는 중").assertIsDisplayed()
                    grid.performTouchInput { swipeDown() }
                    compose.runOnIdle {
                        model.refresh()
                        assertEquals(2, reads)
                    }

                    retry.complete(Unit)
                    model.awaitReady(2)
                    query.assertTextEquals("별")
                    compose.onNodeWithTag("book-$id").assertIsDisplayed()
                    compose.onNodeWithTag("book-$other").assertDoesNotExist()
                    compose.onNodeWithText("1작품").assertIsDisplayed()

                    repository.saveNewWork(NewWorkRequest(title = "작은 별", kind = "COMIC"))
                    model.awaitReady(3)
                    compose.onNodeWithText("2작품").assertIsDisplayed()
                    compose.runOnIdle { assertEquals(2, reads) }
                }
            }
        }

    @Test
    fun failedRefreshKeepsTheLastCardsAndTheRetryButtonLoadsTheLatestRows() =
        runBlocking {
            InMemoryLibrary(compose.activity).use { library ->
                val repository = library.repository
                val old = repository.saveNewWork(NewWorkRequest(title = "처음 작품", kind = "COMIC"))
                val fail = CompletableDeferred<Unit>()
                var reads = 0
                val works = flow {
                    if (++reads == 2) {
                        fail.await()
                        throw SQLiteException("Refresh failed")
                    }
                    emitAll(repository.works)
                }
                withShelf(repository, works) { model ->
                    model.awaitReady(1)
                    compose.onNodeWithTag("libraryGrid").performTouchInput { swipeDown() }
                    compose.runOnIdle { assertEquals(2, reads) }
                    val added = repository.saveNewWork(NewWorkRequest(title = "새 작품", kind = "COMIC"))
                    compose.onNodeWithContentDescription("서재 불러오는 중").assertDoesNotExist()
                    compose.onNodeWithTag("book-$old").assertIsDisplayed()
                    compose.onNodeWithTag("book-$added").assertDoesNotExist()

                    fail.complete(Unit)
                    withTimeout(5.seconds) { model.shelf.first { it is LibraryShelfState.Failed } }
                    compose.onNodeWithText("서재를 새로고침하지 못했어요").assertIsDisplayed()
                    compose.onNodeWithTag("book-$old").assertIsDisplayed()
                    compose.onNodeWithText("다시 불러오기").performClick()
                    model.awaitReady(2)
                    compose.onNodeWithText("다시 불러오기").assertDoesNotExist()
                    compose.onNodeWithTag("book-$added").assertIsDisplayed()
                    compose.runOnIdle { assertEquals(3, reads) }
                }
            }
        }

    private suspend fun withShelf(
        repository: LibraryRepository,
        observedWorks: Flow<List<Work>>,
        search: String = "",
        check: suspend (LibraryViewModel) -> Unit,
    ) {
        val source = object : LibraryRepository by repository {
            override val works = observedWorks
        }
        val model = compose.runOnUiThread {
            LibraryViewModel(
                ObserveLibraryCardsUseCase(source),
                SavedStateHandle(mapOf("search" to search)),
                TestCoverRepository(CoverStorage(compose.activity)),
            )
        }
        try {
            compose.setContent {
                val shelf by model.shelf.collectAsStateWithLifecycle()
                val query by model.search.collectAsStateWithLifecycle()
                SekariTheme(darkTheme = false) {
                    LibraryScreen(
                        shelf = shelf,
                        search = query,
                        padding = PaddingValues(),
                        savedCoverFile = model::savedCoverFile,
                        onSearch = model::search,
                        onRefresh = model::refresh,
                        onAdd = {},
                        onOpenWork = {},
                    )
                }
            }
            check(model)
        } finally {
            model.viewModelScope.coroutineContext.job
                .cancelAndJoin()
        }
    }

    private suspend fun LibraryViewModel.awaitReady(size: Int) {
        withTimeout(5.seconds) { shelf.first { it is LibraryShelfState.Ready && it.items.size == size } }
    }
}
