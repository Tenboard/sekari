package io.github.sekari.feature.library.merge

import android.database.sqlite.SQLiteException
import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.data.Work
import io.github.sekari.data.repository.MergeChoice
import io.github.sekari.data.repository.MergePair
import io.github.sekari.data.repository.MergeSnapshot
import io.github.sekari.data.repository.MergeWorkData
import io.github.sekari.data.repository.WorkMergeRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class WorkMergeViewModelTest {
    private val source = Work(1, "처음", "COMIC", "작가 A", "a.jpg")
    private val target = Work(2, "상대", "COMIC", "작가 B", "b.jpg")
    private val choice = MergeChoice(source.id, authorWorkId = target.id, coverWorkId = source.id)
    private val repository = TestRepository()
    private val models = mutableListOf<WorkMergeViewModel>()

    @After
    fun clear() = runBlocking { onMain { models.forEach { it.viewModelScope.cancel() } } }

    @Test
    fun comparisonRestoresChosenValuesAndAsksAgainWhenTheSelectedValueChanged() =
        runBlocking {
            val handle = SavedStateHandle()
            val original = start(handle)
            select(original)
            onMain { original.chooseInfo(choice) }
            val restored = start(restoredHandle(handle))
            assertEquals(choice, restored.comparison().choice)
            repository.entries = listOf(source, target.copy(authorDisplay = "바뀐 작가"))
            val changed = start(restoredHandle(handle)).comparison()
            assertEquals(choice.copy(authorWorkId = null), changed.choice)
            assertEquals("바뀐 작가", changed.pair.authorOptions.values[target.id])
            repository.entries = listOf(source)
            val missing = start(restoredHandle(handle)).await { it.page is MergePage.Choose }.page as MergePage.Choose
            assertNotNull(missing.notice)
            assertEquals(0, repository.writes)
        }

    @Test
    fun failedComparisonRestoreRetriesWithTheSavedSelection() =
        runBlocking {
            val handle = SavedStateHandle()
            val original = start(handle)
            select(original)
            onMain { original.chooseInfo(choice) }

            repository.failPair = true
            val restored = start(restoredHandle(handle))
            val failed = restored.await { it.error != null }
            assertEquals(MergePage.Opening, failed.page)
            repository.failPair = false
            onMain { requireNotNull(failed.error).retry() }
            assertEquals(choice, restored.comparison().choice)
            assertEquals(0, repository.writes)
        }

    @Test
    fun candidateQueryFailureCanRetryWhileThePickerRemainsOpen() =
        runBlocking {
            repository.failCandidates = true
            val model = start()
            val emissions = Channel<Result<List<Work>>>(Channel.UNLIMITED)
            val collector = launch { model.candidates.filterNotNull().collect { emissions.send(it) } }
            try {
                withTimeout(5.seconds) {
                    assertTrue(emissions.receive().exceptionOrNull() is SQLiteException)
                    repository.failCandidates = false
                    onMain { model.retryCandidates() }
                    assertEquals(repository.entries, emissions.receive().getOrThrow())
                }
                assertEquals(2, repository.candidateReads)
            } finally {
                collector.cancel()
            }
        }

    @Test
    fun cancelAfterPickerReadFailureClosesWithoutAnotherRepositoryRead() =
        runBlocking {
            val model = start()
            select(model)
            repository.failLoadWork = true
            var closed = false
            onMain {
                model.back(onClose = { error("후보 목록으로 돌아가는 중입니다") }, onOpenWork = { error("합치기 전입니다") })
            }
            val failed = model.await { it.error != null }
            assertTrue(failed.canCancelComparison)
            val readsBeforeCancel = repository.reads
            onMain { model.cancelComparison { closed = true } }
            assertTrue(closed)
            assertEquals(readsBeforeCancel, repository.reads)
            assertEquals(0, repository.writes)
        }

    @Test
    fun duplicateTapAndNavigationWaitForTheCommitAndRecreationOpensTheResult() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            repository.commitGate = gate
            val handle = SavedStateHandle()
            val model = start(handle)
            val picker = model.await { it.page is MergePage.Choose }.page
            select(model)
            var left = false
            onMain {
                model.ifIdle(picker) { left = true }
                model.chooseInfo(choice)
                model.merge()
                model.merge()
                model.cancelComparison { left = true }
                model.back(onClose = { left = true }, onOpenWork = { left = true })
                model.select(source.id)
                model.chooseInfo(MergeChoice(target.id))
            }
            assertFalse(left)
            assertTrue(model.uiState.value.busy)
            assertFalse(model.uiState.value.canCancelComparison)
            gate.complete(Unit)
            model.await { it.page is MergePage.Merged && !it.busy }
            onMain { model.cancelComparison { left = true } }
            assertFalse(left)
            val reopened = start(restoredHandle(handle))
            val page = reopened.await { it.page is MergePage.Merged && !it.busy }.page as MergePage.Merged
            assertEquals(source.id, page.keptWorkId)
            assertEquals(1, repository.writes)
            assertEquals(0, repository.candidateReads)
        }

    @Test
    fun failedResultLoadAfterMergeRetriesOnlyTheKeptWork() =
        runBlocking {
            val model = start()
            select(model)
            repository.failLoadWork = true
            onMain {
                model.chooseInfo(choice.copy(keptWorkId = target.id))
                model.merge()
            }

            val failed = model.await { it.error != null }
            assertEquals(MergePage.Merged(target.id), failed.page)
            assertEquals(listOf(source.id, target.id), repository.loadedWorkIds)
            assertEquals(1, repository.writes)

            val updatedTarget = target.copy(title = "재시도 전에 수정한 제목")
            repository.entries = listOf(updatedTarget)
            repository.failLoadWork = false
            onMain { requireNotNull(failed.error).retry() }
            val state = model.await { (it.page as? MergePage.Merged)?.result != null }
            val result = requireNotNull((state.page as MergePage.Merged).result)
            assertEquals(listOf(updatedTarget), result.snapshot.works)
            assertEquals(listOf(source.id, target.id, target.id), repository.loadedWorkIds)
            assertEquals(listOf(source.id to target.id), repository.comparedWorkIds)
            assertEquals(1, repository.writes)
        }

    @Test
    fun resultLoadFailureOnReopenStillOpensTheKeptWorkDetail() =
        runBlocking {
            repository.committed = target.id
            repository.failLoadWork = true
            val model = start()
            val failed = model.await { it.error != null }
            assertEquals(MergePage.Merged(target.id), failed.page)
            var openedWorkId: Long? = null
            onMain {
                model.back(onClose = { error("이미 합쳤습니다") }, onOpenWork = { openedWorkId = it })
            }
            assertEquals(target.id, openedWorkId)
            assertEquals(listOf(target.id), repository.loadedWorkIds)
            assertTrue(repository.comparedWorkIds.isEmpty())
            assertEquals(0, repository.writes)
        }

    private fun restoredHandle(handle: SavedStateHandle): SavedStateHandle =
        SavedStateHandle(handle.keys().associateWith { key -> handle.get<Bundle>(key)?.let(::Bundle) })

    private suspend fun start(handle: SavedStateHandle = SavedStateHandle()) =
        onMain {
            WorkMergeViewModel(repository, handle, source.id, "merge").also(models::add)
        }

    private suspend fun select(model: WorkMergeViewModel) {
        model.await { it.page is MergePage.Choose }
        onMain { model.select(target.id) }
        model.comparison()
    }

    private suspend fun WorkMergeViewModel.comparison() = await { it.page is MergePage.Compare }.page as MergePage.Compare

    private suspend fun WorkMergeViewModel.await(predicate: (MergeUiState) -> Boolean) = withTimeout(5.seconds) { uiState.first(predicate) }

    private suspend fun <T> onMain(action: () -> T): T = withContext(Dispatchers.Main) { action() }

    private inner class TestRepository : WorkMergeRepository {
        var entries = listOf(source, target)
        var committed: Long? = null
        val loadedWorkIds = mutableListOf<Long>()
        val comparedWorkIds = mutableListOf<Pair<Long, Long>>()
        private var commitReads = 0
        val reads get() = loadedWorkIds.size + comparedWorkIds.size + commitReads + candidateReads
        var writes = 0
        var candidateReads = 0
        var failCandidates = false
        var failPair = false
        var failLoadWork = false
        var commitGate: CompletableDeferred<Unit>? = null
        override val works = flow {
            candidateReads++
            if (failCandidates) throw SQLiteException("목록 읽기 실패")
            emit(entries)
        }

        override fun savedCoverFile(fileName: String) = null

        override suspend fun completedWorkId(operationId: String): Long? {
            commitReads++
            return committed
        }

        override suspend fun loadWork(workId: Long): MergeWorkData? {
            loadedWorkIds += workId
            if (failLoadWork) throw SQLiteException("작품 읽기 실패")
            val work = entries.find { it.id == workId } ?: return null
            return MergeWorkData(snapshot(listOf(work)), emptySet())
        }

        override suspend fun pair(
            firstId: Long,
            secondId: Long,
        ): MergePair {
            comparedWorkIds += firstId to secondId
            check(!failPair)
            val before = snapshot(entries.filter { it.id == firstId || it.id == secondId })
            return MergePair(firstId, secondId, before, emptySet())
        }

        private fun snapshot(works: List<Work>) = MergeSnapshot(works, emptyList(), emptyList(), emptyList())

        override suspend fun merge(
            operationId: String,
            pair: MergePair,
            choice: MergeChoice,
        ): Long {
            writes++
            commitGate?.await()
            committed = choice.keptWorkId
            return choice.keptWorkId
        }
    }
}
