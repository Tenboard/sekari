package io.github.sekari.feature.library.registration

import android.graphics.Bitmap
import android.graphics.Color
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.EditionUnit
import io.github.sekari.data.Work
import io.github.sekari.data.WorkDetailRecord
import io.github.sekari.data.metadata.MetadataCandidate
import io.github.sekari.data.metadata.MetadataLookupResult
import io.github.sekari.data.metadata.MetadataParseFailureReason
import io.github.sekari.data.metadata.WorkMetadata
import io.github.sekari.data.metadata.WorkMetadataResult
import io.github.sekari.data.model.NewWorkItem
import io.github.sekari.data.model.NewWorkRequest
import io.github.sekari.data.model.Platform
import io.github.sekari.data.model.ValueSource
import io.github.sekari.data.model.WorkFieldEdit
import io.github.sekari.data.model.WorkInfoEdit
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.InMemoryLibrary
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.data.repository.WorkMetadataRepository
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class RegistrationWorkInfoViewModelTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val storage = CoverStorage(instrumentation.targetContext)
    private val store = ViewModelStore()
    private val models = mutableListOf<RegistrationViewModel>()
    private val savedCovers = mutableListOf<String>()
    private val url = "https://series.naver.com/comic/detail.series?productNo=123"
    private val imageUrl = "https://example.com/link-cover.png"
    private val metadata = WorkMetadataResult(
        originalUrl = url,
        finalUrl = url,
        resolvedPlatform = Platform.NAVER_SERIES,
        metadata = WorkMetadata(
            title = MetadataCandidate("같은 제목", ValueSource.HTML),
            coverImageUrl = MetadataCandidate(imageUrl, ValueSource.HTML),
        ),
    )

    @After
    fun tearDown() =
        runBlocking {
            instrumentation.runOnMainSync { store.clear() }
            withTimeout(5.seconds) { models.forEach { it.viewModelScope.coroutineContext[Job]?.join() } }
            savedCovers.forEach { storage.deleteSavedCover(it) }
        }

    @Test
    fun aSingleCandidateUsesAnIndependentSavedCoverAndLinkInfoRestoresOnlyItsOwnFields() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val savedName = createSavedCover()
                val original = requireNotNull(storage.savedFileFor(savedName))
                val bytes = original.readBytes()
                val workId = library.repository.saveNewWork(NewWorkRequest("같은 제목", "COMIC", "만화 작가", coverFileName = savedName))
                val before = library.repository.observeWorkDetail(workId).first()
                var metadataRequests = 0
                var imageRequests = 0
                val model = model(
                    library.repository,
                    covers = TestCoverRepository(storage) {
                        imageRequests++
                        preview(Color.RED)
                    },
                    lookup = {
                        metadataRequests++
                        MetadataLookupResult.Success(metadata)
                    },
                )
                onMain { model.startSharedDraft("공유 제목\n$url") }
                model.awaitInfo()
                val databasePreview = model.readyCover()
                assertNull(databasePreview.url)
                assertArrayEquals(bytes, databasePreview.file.readBytes())
                assertFalse(original == databasePreview.file)
                assertEquals("같은 제목", model.state.value.title)
                assertEquals("만화 작가", model.state.value.author)
                assertEquals(RegistrationKind.COMIC, model.state.value.kind)
                assertEquals(0, imageRequests)
                val action = requireNotNull(model.linkInfoAction.value)
                onMain {
                    model.onCoverPreviewDecoded(databasePreview, true)
                    model.onAction(RegistrationAction.UnitChanged(1, RegistrationUnit.VOLUME))
                    model.onAction(RegistrationAction.RangeStartChanged(1, 2, "4"))
                    model.onAction(RegistrationAction.RangeEndChanged(1, 2, "6"))
                }
                val items = model.state.value.items
                onMain { model.useLinkInfo(action) }
                val linkPreview = model.readyCover()
                assertEquals(imageUrl, linkPreview.url)
                onMain { model.onCoverPreviewDecoded(linkPreview, true) }
                assertEquals("", model.state.value.author)
                assertEquals(RegistrationKind.UNKNOWN, model.state.value.kind)
                assertEquals(items, model.state.value.items)
                assertEquals(1, imageRequests)
                assertEquals(before, library.repository.observeWorkDetail(workId).first())

                onMain { model.onAction(RegistrationAction.FetchMetadata(1)) }
                model.awaitInfo()
                val latest = requireNotNull(model.linkInfoAction.value)
                val current = model.state.value
                onMain { model.useLinkInfo(action) }
                assertEquals(current, model.state.value)
                onMain { model.useLinkInfo(latest) }
                model.readyCover()
                assertEquals(1, metadataRequests)
                assertEquals(1, imageRequests)
                assertArrayEquals(bytes, original.readBytes())
            }
        }

    @Test
    fun exactLinksChooseTheStoredWorkBeforeADifferentWorkWithTheFetchedTitle() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val stored = library.repository.saveNewWork(
                    NewWorkRequest(
                        "저장한 제목",
                        "COMIC",
                        "저장 작가",
                        items = listOf(
                            NewWorkItem(Platform.NAVER_SERIES, rawInput = url),
                        ),
                    ),
                )
                library.repository.saveNewWork(NewWorkRequest("같은 제목", "LIGHT_NOVEL", "소설 작가"))
                val model = model(library.repository)
                onMain { model.startSharedDraft("$url") }
                model.awaitInfo()
                assertEquals("저장한 제목", model.state.value.title)
                assertEquals("저장 작가", model.state.value.author)
                assertEquals(RegistrationKind.COMIC, model.state.value.kind)
                assertEquals(
                    2,
                    library.repository.works
                        .first()
                        .size,
                )
                assertEquals(
                    stored,
                    library.repository
                        .findWorkCandidates("", Platform.NAVER_SERIES, url)
                        .single()
                        .work.id,
                )
            }
        }

    @Test
    fun aManualShortLinkUsesTheVerifiedFinalLinkAndRestoresTheKindChosenBeforeLookup() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                library.repository.saveNewWork(
                    NewWorkRequest("저장 제목", "COMIC", "저장 작가", items = listOf(NewWorkItem(Platform.NAVER_SERIES, rawInput = url))),
                )
                val shortUrl = "https://naver.me/example"
                val model = model(library.repository, lookup = {
                    MetadataLookupResult.Success(
                        metadata.copy(originalUrl = shortUrl, metadata = metadata.metadata.copy(coverImageUrl = null)),
                    )
                })
                onMain {
                    model.onAction(RegistrationAction.TitleChanged("수동 제목"))
                    model.onAction(RegistrationAction.KindChanged(RegistrationKind.LIGHT_NOVEL))
                    model.onAction(RegistrationAction.LinkChanged(1, shortUrl))
                    model.onAction(RegistrationAction.UnitChanged(1, RegistrationUnit.EPISODE))
                    model.onAction(RegistrationAction.FetchMetadata(1))
                }
                model.awaitInfo()
                assertEquals("저장 제목", model.state.value.title)
                assertEquals(RegistrationKind.COMIC, model.state.value.kind)
                val item = model.state.value.items
                    .single()
                assertEquals(shortUrl, item.rawLink)
                assertEquals(Platform.NAVER_SERIES, item.platform)
                assertEquals(RegistrationUnit.EPISODE, item.unit)
                onMain { model.useLinkInfo(requireNotNull(model.linkInfoAction.value)) }
                assertEquals("같은 제목", model.state.value.title)
                assertEquals("", model.state.value.author)
                assertEquals(RegistrationKind.LIGHT_NOVEL, model.state.value.kind)
                assertEquals(
                    item,
                    model.state.value.items
                        .single(),
                )
            }
        }

    @Test
    fun anUnsupportedSharedLinkMatchesTheSharedTitleWithoutFetchingMetadata() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                library.repository.saveNewWork(NewWorkRequest("같은 제목", "COMIC", "저장 작가"))
                val model = model(library.repository, lookup = { error("Unsupported links must not be fetched") })
                onMain { model.startSharedDraft("같은 제목\nhttps://example.com/book") }
                model.awaitInfo()
                assertEquals(RegistrationKind.COMIC, model.state.value.kind)
                onMain { model.useLinkInfo(requireNotNull(model.linkInfoAction.value)) }
                assertEquals("같은 제목", model.state.value.title)
                assertEquals("", model.state.value.author)
                assertEquals(RegistrationKind.UNKNOWN, model.state.value.kind)
            }
        }

    @Test
    fun aFailedMetadataLookupCanStillMatchTheStoredOriginalLink() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                library.repository.saveNewWork(
                    NewWorkRequest("저장 제목", "COMIC", items = listOf(NewWorkItem(Platform.NAVER_SERIES, rawInput = url))),
                )
                val entered = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val repository = object : LibraryRepository by library.repository {
                    override suspend fun findWorkCandidates(
                        title: String,
                        platform: Platform,
                        originalUrl: String?,
                        verifiedFinalUrl: String?,
                    ): List<WorkDetailRecord> {
                        entered.complete(Unit)
                        release.await()
                        return library.repository.findWorkCandidates(title, platform, originalUrl, verifiedFinalUrl)
                    }
                }
                val model =
                    model(repository, lookup = { MetadataLookupResult.Failure.Parse(MetadataParseFailureReason.METADATA_UNAVAILABLE) })
                try {
                    onMain { model.startSharedDraft(url) }
                    withTimeout(5.seconds) { entered.await() }
                    assertTrue(model.state.value.metadata is RegistrationMetadataState.Failed)
                    assertTrue(model.state.value.workInfoLoading)
                    assertTrue(model.state.value.inputLocked)
                    onMain { model.onAction(RegistrationAction.TitleChanged("조회 도중 변경")) }
                    assertEquals("", model.state.value.title)
                    release.complete(Unit)
                    model.awaitInfo()
                    assertEquals("저장 제목", model.state.value.title)
                    assertEquals(RegistrationKind.COMIC, model.state.value.kind)
                } finally {
                    release.complete(Unit)
                }
            }
        }

    @Test
    fun aLateLinkCoverCannotReplaceTheSavedCoverSelectedFromMultipleCandidates() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val savedName = createSavedCover()
                val comic = library.repository.saveNewWork(NewWorkRequest("같은 제목", "COMIC", coverFileName = savedName))
                library.repository.saveNewWork(NewWorkRequest("같은 제목", "LIGHT_NOVEL"))
                val started = CompletableDeferred<Job>()
                val release = CompletableDeferred<Unit>()
                val lateFile = preview(Color.RED)
                val model = model(
                    library.repository,
                    covers = TestCoverRepository(storage) {
                        started.complete(requireNotNull(currentCoroutineContext()[Job]))
                        withContext(NonCancellable) {
                            release.await()
                            lateFile
                        }
                    },
                )
                try {
                    onMain { model.startSharedDraft(url) }
                    model.awaitInfo()
                    val oldJob = withTimeout(5.seconds) { started.await() }
                    onMain { model.selectWorkInfoCandidate(requireNotNull(model.workInfoCandidates.value), comic) }
                    model.awaitInfo()
                    val savedPreview = model.readyCover()
                    onMain { model.onCoverPreviewDecoded(savedPreview, true) }
                    release.complete(Unit)
                    withTimeout(5.seconds) { oldJob.join() }
                    assertTrue(model.coverPreview.value === savedPreview)
                    assertFalse(lateFile.exists())
                    assertTrue(requireNotNull(storage.savedFileFor(savedName)).isFile)
                } finally {
                    release.complete(Unit)
                }
            }
        }

    @Test
    fun ambiguousTitlesRemainUnselectedUntilTheUserChoosesAndOldChoicesCannotApply() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                library.repository.saveNewWork(NewWorkRequest("같은 제목", "COMIC", "만화 작가"))
                val novel = library.repository.saveNewWork(NewWorkRequest("같은 제목", "LIGHT_NOVEL", "소설 작가"))
                val model = model(library.repository)
                onMain { model.startSharedDraft(url) }
                model.awaitInfo()
                val choices = requireNotNull(model.workInfoCandidates.value)
                assertEquals(2, choices.works.size)
                assertEquals(RegistrationKind.UNKNOWN, model.state.value.kind)
                assertNull(model.linkInfoAction.value)
                onMain { model.selectWorkInfoCandidate(choices, novel) }
                model.awaitInfo()
                assertEquals("소설 작가", model.state.value.author)
                assertEquals(RegistrationKind.LIGHT_NOVEL, model.state.value.kind)
                onMain { model.onAction(RegistrationAction.TitleChanged("직접 수정")) }
                val edited = model.state.value
                onMain { model.selectWorkInfoCandidate(choices, novel) }
                assertEquals(edited, model.state.value)
            }
        }

    @Test
    fun aCandidateChangedInTheDatabaseIsNotAppliedFromAnOldSelection() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val work = library.repository.saveNewWork(NewWorkRequest("같은 제목", "COMIC", "이전 작가"))
                library.repository.saveNewWork(NewWorkRequest("같은 제목", "LIGHT_NOVEL"))
                val model = model(library.repository)
                onMain { model.startSharedDraft(url) }
                model.awaitInfo()
                val choices = requireNotNull(model.workInfoCandidates.value)
                library.repository.updateWorkInfo(work, WorkInfoEdit(authorDisplay = WorkFieldEdit("이전 작가", "새 작가")))
                onMain { model.selectWorkInfoCandidate(choices, work) }
                model.awaitInfo()
                assertEquals(RegistrationKind.UNKNOWN, model.state.value.kind)
                assertNull(model.linkInfoAction.value)
                assertTrue(
                    model.message.value
                        .orEmpty()
                        .contains("바뀌었어요"),
                )
            }
        }

    @Test
    fun aCancelledQueryCompletingAfterANewerQueryCannotOverwriteTheNewWork() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val oldId = library.repository.saveNewWork(NewWorkRequest("이전 제목", "COMIC"))
                library.repository.saveNewWork(NewWorkRequest("새 제목", "LIGHT_NOVEL"))
                val started = CompletableDeferred<Job>()
                val release = CompletableDeferred<Unit>()
                var queryCount = 0
                val repository = object : LibraryRepository by library.repository {
                    override suspend fun findWorkCandidates(
                        title: String,
                        platform: Platform,
                        originalUrl: String?,
                        verifiedFinalUrl: String?,
                    ): List<WorkDetailRecord> {
                        if (++queryCount != 1) return library.repository.findWorkCandidates(title, platform, originalUrl, verifiedFinalUrl)
                        val snapshot = requireNotNull(library.repository.observeWorkDetail(oldId).first())
                        started.complete(requireNotNull(currentCoroutineContext()[Job]))
                        return withContext(NonCancellable) {
                            release.await()
                            listOf(snapshot)
                        }
                    }
                }
                val newUrl = "https://series.naver.com/comic/detail.series?productNo=456"
                val model = model(repository, lookup = { input ->
                    val title = if (input == url) "이전 제목" else "새 제목"
                    MetadataLookupResult.Success(
                        metadata.copy(
                            originalUrl = input,
                            finalUrl = input,
                            metadata = WorkMetadata(title = MetadataCandidate(title, ValueSource.HTML)),
                        ),
                    )
                })
                try {
                    onMain { model.startSharedDraft(url) }
                    val oldJob = withTimeout(5.seconds) { started.await() }
                    onMain {
                        model.cancelMetadata()
                        model.onAction(RegistrationAction.LinkChanged(1, newUrl))
                        model.onAction(RegistrationAction.FetchMetadata(1))
                    }
                    model.awaitInfo()
                    assertEquals(RegistrationKind.LIGHT_NOVEL, model.state.value.kind)
                    val current = model.state.value
                    release.complete(Unit)
                    withTimeout(5.seconds) { oldJob.join() }
                    assertEquals(current, model.state.value)
                    assertEquals(
                        newUrl,
                        model.linkInfoAction.value
                            ?.source
                            ?.originalUrl,
                    )
                } finally {
                    release.complete(Unit)
                }
            }
        }

    @Test
    fun closingDuringAnUncancellableSavedCoverCopyCleansOnlyTheLateCopy() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val originalName = createSavedCover()
                library.repository.saveNewWork(NewWorkRequest("같은 제목", "COMIC", coverFileName = originalName))
                val original = requireNotNull(storage.savedFileFor(originalName))
                val bytes = original.readBytes()
                val delegate = TestCoverRepository(storage)
                val copied = CompletableDeferred<String>()
                val job = CompletableDeferred<Job>()
                val release = CompletableDeferred<Unit>()
                val covers = object : CoverRepository by delegate {
                    override suspend fun copySavedCover(fileName: String): String? {
                        job.complete(requireNotNull(currentCoroutineContext()[Job]))
                        return withContext(NonCancellable) {
                            val name = requireNotNull(delegate.copySavedCover(fileName))
                            copied.complete(name)
                            release.await()
                            name
                        }
                    }
                }
                val saved = SavedStateHandle()
                val model = model(library.repository, covers = covers, saved = saved)
                try {
                    onMain { model.startSharedDraft(url) }
                    val name = withTimeout(5.seconds) { copied.await() }
                    onMain { model.closeRegistration() }
                    withTimeout(5.seconds) { model.closed.first { it } }
                    release.complete(Unit)
                    withTimeout(5.seconds) { job.await().join() }
                    assertFalse(requireNotNull(storage.fileFor(name)).exists())
                    assertArrayEquals(bytes, original.readBytes())
                    assertNull(model.linkInfoAction.value)
                    onMain { assertNull(saved.get<ArrayList<String>>("registrationDraft")) }
                } finally {
                    release.complete(Unit)
                }
            }
        }

    @Test
    fun anOldSavedCoverDecodeCannotReplaceTheChosenLinkCover() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val name = createSavedCover()
                library.repository.saveNewWork(NewWorkRequest("같은 제목", "COMIC", coverFileName = name))
                val saved = SavedStateHandle()
                val model = model(library.repository, covers = TestCoverRepository(storage) { preview(Color.RED) }, saved = saved)
                onMain { model.startSharedDraft(url) }
                model.awaitInfo()
                val old = model.readyCover()
                onMain { model.useLinkInfo(requireNotNull(model.linkInfoAction.value)) }
                val current = model.readyCover()
                val reopened = model(library.repository, saved = saved.restoredCopy())
                assertEquals(RegistrationCoverPreview.None, reopened.coverPreview.value)
                onMain { model.onCoverPreviewDecoded(old, true) }
                assertTrue(model.coverPreview.value === current)
                onMain { model.onCoverPreviewDecoded(current, true) }
                val selected = withTimeout(5.seconds) { model.coverFile.filterNotNull().first() }
                assertEquals(current.file, selected)
                assertTrue(requireNotNull(storage.savedFileFor(name)).isFile)
            }
        }

    @Test
    fun missingSavedAndLinkCoversClearTheSelectionInsteadOfKeepingAnotherWorksCover() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                library.repository.saveNewWork(NewWorkRequest("같은 제목", "COMIC", "이전 작가", coverFileName = "${UUID.randomUUID()}.png"))
                val manual = preview(Color.GREEN)
                val saved = SavedStateHandle(mapOf("selectedCover" to manual.name))
                val model =
                    model(library.repository, saved = saved, lookup = {
                        MetadataLookupResult.Success(metadata.copy(metadata = metadata.metadata.copy(coverImageUrl = null)))
                    })
                onMain { model.startSharedDraft(url) }
                model.awaitInfo()
                assertEquals(RegistrationCoverPreview.None, model.coverPreview.value)
                withTimeout(5.seconds) { model.coverFile.first { it == null } }
                onMain { model.useLinkInfo(requireNotNull(model.linkInfoAction.value)) }
                assertEquals(RegistrationCoverPreview.None, model.coverPreview.value)
                assertEquals("", model.state.value.author)
                assertEquals(RegistrationKind.UNKNOWN, model.state.value.kind)
            }
        }

    @Test
    fun rejectedInputKeepsTheCurrentWorkInfoActionAndCandidateSelectionUsable() =
        runBlocking {
            for (multipleCandidates in listOf(false, true)) {
                InMemoryLibrary(instrumentation.targetContext).use { library ->
                    val comic = library.repository.saveNewWork(NewWorkRequest("같은 제목", "COMIC", "DB 작가"))
                    if (multipleCandidates) library.repository.saveNewWork(NewWorkRequest("같은 제목", "LIGHT_NOVEL", "DB 작가"))
                    val work = requireNotNull(library.repository.observeWorkDetail(comic).first()).work
                    val initial = draftAtSavedLimit(work)
                    val model = model(
                        library.repository,
                        saved = SavedStateHandle(mapOf("registrationDraft" to initial.toSavedValues())),
                        lookup = { MetadataLookupResult.Success(metadata.copy(metadata = metadata.metadata.copy(coverImageUrl = null))) },
                    )
                    onMain { model.onAction(RegistrationAction.FetchMetadata(1)) }
                    val before = model.awaitInfo()
                    val action = model.linkInfoAction.value
                    val candidates = model.workInfoCandidates.value
                    assertTrue(action != null || candidates != null)
                    val changedTitle = before.title + "수정"
                    assertFalse(registrationDraftFitsSavedState(before.copy(title = changedTitle).toSavedValues()))

                    onMain { model.onAction(RegistrationAction.TitleChanged(changedTitle)) }
                    assertEquals(before, model.state.value)
                    assertEquals(action, model.linkInfoAction.value)
                    assertEquals(candidates, model.workInfoCandidates.value)
                    if (candidates != null) {
                        onMain { model.selectWorkInfoCandidate(candidates, comic) }
                        model.awaitInfo()
                    }
                    onMain { model.useLinkInfo(requireNotNull(model.linkInfoAction.value)) }
                    assertEquals("", model.state.value.author)
                    assertEquals(RegistrationKind.UNKNOWN, model.state.value.kind)
                }
            }
        }

    @Test
    fun aDatabaseLookupFailureKeepsTheFetchedFieldsAndReportsTheFailure() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val repository = object : LibraryRepository by library.repository {
                    override suspend fun findWorkCandidates(
                        title: String,
                        platform: Platform,
                        originalUrl: String?,
                        verifiedFinalUrl: String?,
                    ): List<WorkDetailRecord> = throw IOException("Synthetic database failure")
                }
                val model = model(repository)
                onMain { model.startSharedDraft(url) }
                model.awaitInfo()
                assertEquals("같은 제목", model.state.value.title)
                assertEquals(RegistrationKind.UNKNOWN, model.state.value.kind)
                assertNull(model.linkInfoAction.value)
                assertNull(model.workInfoCandidates.value)
                assertEquals("기존 작품을 확인하지 못했어요. 링크 정보는 유지했어요.", model.message.value)
            }
        }

    @Test
    fun stoppingBeforeWorkCoverDecodeRestoresTheCopyAndSavesItWithTheNewWork() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val originalName = createSavedCover()
                val original = requireNotNull(storage.savedFileFor(originalName))
                val bytes = original.readBytes()
                val workId = library.repository.saveNewWork(NewWorkRequest("같은 제목", "COMIC", "서재 작가", coverFileName = originalName))
                val saved = SavedStateHandle()
                val first = model(library.repository, saved = saved)
                onMain { first.startSharedDraft(url) }
                first.awaitInfo()
                val beforeStop = first.readyCover()
                onMain { first.cancelMetadata() }
                assertTrue(first.coverPreview.value === beforeStop)
                assertTrue(beforeStop.file.isFile)

                val restored = model(library.repository, saved = saved.restoredCopy(), lookup = { error("복원 중에는 다시 조회하지 않습니다.") })
                onMain { restored.startSharedDraft(url) }
                val afterRestore = restored.readyCover()
                assertEquals(beforeStop.file, afterRestore.file)
                assertNull(afterRestore.url)
                onMain {
                    restored.onCoverPreviewDecoded(beforeStop, true)
                    assertFalse(restored.coverReadyForSave.value)
                    restored.registerNewWork()
                    assertFalse(restored.saving.value)
                    assertNull(restored.workChoice.value)
                    restored.onCoverPreviewDecoded(afterRestore, true)
                    restored.registerNewWork()
                }
                withTimeout(5.seconds) { restored.workChoice.filterNotNull().first() }
                onMain { restored.saveAsNewWork() }
                withTimeout(5.seconds) { restored.closed.first { it } }

                val created = library.repository.works
                    .first()
                    .single { it.id != workId }
                assertEquals("서재 작가", created.authorDisplay)
                val savedName = requireNotNull(created.coverFileName)
                savedCovers += savedName
                assertFalse(savedName == originalName)
                assertArrayEquals(bytes, requireNotNull(storage.savedFileFor(savedName)).readBytes())
                assertArrayEquals(bytes, original.readBytes())
                assertFalse(beforeStop.file.exists())
            }
        }

    @Test
    fun aRestoredDatabaseCoverCanBeSavedWithoutReusingOrDeletingTheOriginalFile() =
        runBlocking {
            InMemoryLibrary(instrumentation.targetContext).use { library ->
                val original = createSavedCover()
                val originalId = library.repository.saveNewWork(NewWorkRequest("같은 제목", "COMIC", coverFileName = original))
                val before = library.repository.observeWorkDetail(originalId).first()
                val saved = SavedStateHandle()
                val shortUrl = "https://naver.me/example"
                val rawInput = "같은 제목\n$shortUrl"
                val model = model(library.repository, saved = saved, lookup = {
                    MetadataLookupResult.Success(metadata.copy(originalUrl = shortUrl))
                })
                onMain { model.startSharedDraft(rawInput) }
                model.awaitInfo()
                val preview = model.readyCover()
                onMain {
                    model.onCoverPreviewDecoded(preview, true)
                    model.onAction(RegistrationAction.UnitChanged(1, RegistrationUnit.EPISODE))
                    model.onAction(RegistrationAction.RangeStartChanged(1, 2, "4"))
                    model.onAction(RegistrationAction.RangeEndChanged(1, 2, "6"))
                }
                val snapshot = saved.restoredCopy()
                val restored = model(library.repository, saved = snapshot)
                assertEquals(
                    RegistrationKind.UNKNOWN,
                    restored.state.value.workInfoOverride
                        ?.previousKind,
                )
                assertNull(restored.linkInfoAction.value)
                onMain { restored.registerNewWork() }
                withTimeout(5.seconds) { restored.workChoice.filterNotNull().first() }
                onMain { restored.saveAsNewWork() }
                withTimeout(5.seconds) { restored.closed.first { it } }
                val created = library.repository.works
                    .first()
                    .single { it.id != originalId }
                val persisted = requireNotNull(created.coverFileName)
                savedCovers += persisted
                assertFalse(persisted == original)
                assertArrayEquals(
                    requireNotNull(storage.savedFileFor(original)).readBytes(),
                    requireNotNull(storage.savedFileFor(persisted)).readBytes(),
                )
                assertEquals(before, library.repository.observeWorkDetail(originalId).first())
                val detail = requireNotNull(library.repository.observeWorkDetail(created.id).first())
                val edition = detail.editions.single()
                assertEquals(EditionUnit.EPISODE, edition.edition.unit)
                val link = edition.holdings.single()
                assertEquals(Platform.NAVER_SERIES.name, link.platform)
                assertEquals(shortUrl, link.url)
                assertNull(link.finalUrl)
                assertEquals(listOf(4L..6L), link.ranges.map { it.startNumber..it.endNumber })
                val storedLink = library.repository.entries
                    .first()
                    .single()
                    .links
                    .single()
                assertEquals(rawInput, storedLink.rawInput)
                assertEquals(ValueSource.SHARED_TEXT.name, storedLink.urlSource)
                assertEquals(ValueSource.HTML.name, storedLink.platformSource)
                assertFalse(preview.file.exists())
                onMain { assertNull(snapshot.get<ArrayList<String>>("registrationDraft")) }
            }
        }

    private fun draftAtSavedLimit(work: Work): RegistrationUiState {
        val paddedItems = (3L..7L).map { id ->
            RegistrationItem(
                id,
                Platform.NAVER_SERIES,
                "https://series.naver.com/comic/detail.series?productNo=99$id&padding=" + "a".repeat(15_000),
            )
        }
        val initial = RegistrationUiState(
            items = listOf(RegistrationItem(1, Platform.NAVER_SERIES, url, ranges = listOf(RegistrationRange(2)))) + paddedItems,
            nextId = 8,
        )
        val applied = reduceRegistration(initial, RegistrationAction.ApplyWorkInfo(1, url, work))
        val prefix = "https://series.naver.com/comic/detail.series?productNo=997&padding="

        fun padded(length: Int) =
            applied.copy(
                items =
                    applied.items.dropLast(1) + applied.items.last().copy(rawLink = prefix + "a".repeat(length)),
            )
        var minimum = 0
        var maximum = MAX_SHARE_LENGTH - prefix.length
        while (minimum < maximum) {
            val middle = (minimum + maximum + 1) / 2
            if (registrationDraftFitsSavedState(padded(middle).toSavedValues())) minimum = middle else maximum = middle - 1
        }
        return padded(minimum)
    }

    private fun model(
        library: LibraryRepository,
        covers: CoverRepository = TestCoverRepository(storage),
        saved: SavedStateHandle = SavedStateHandle(),
        lookup: suspend (String) -> MetadataLookupResult = { MetadataLookupResult.Success(metadata) },
    ): RegistrationViewModel {
        lateinit var model: RegistrationViewModel
        instrumentation.runOnMainSync {
            model = RegistrationViewModel(covers, saved, LookupRegistrationMetadataUseCase(WorkMetadataRepository(lookup)), library)
            store.put(models.size.toString(), model)
            models += model
        }
        return model
    }

    private fun preview(color: Int): File {
        val file = requireNotNull(storage.fileFor("${UUID.randomUUID()}.png"))
        file.parentFile?.mkdirs()
        val bitmap = Bitmap.createBitmap(8, 6, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        return file
    }

    private suspend fun createSavedCover(): String {
        val file = preview(Color.BLUE)
        val name = storage.persistCover(file)
        storage.delete(file.name)
        savedCovers += name
        return name
    }

    private suspend fun RegistrationViewModel.awaitInfo(): RegistrationUiState = withTimeout(5.seconds) { state.first { !it.inputLocked } }

    private suspend fun RegistrationViewModel.readyCover(): RegistrationCoverPreview.Ready =
        withTimeout(5.seconds) { coverPreview.first { it is RegistrationCoverPreview.Ready } } as RegistrationCoverPreview.Ready

    private suspend fun SavedStateHandle.restoredCopy(): SavedStateHandle =
        onMain { SavedStateHandle(keys().associateWith { get<Any?>(it) }) }

    private suspend fun <T> onMain(block: suspend () -> T): T = withContext(Dispatchers.Main) { block() }
}
