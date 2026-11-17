package io.github.sekari.feature.library.registration

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sekari.data.CoverStorage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RegistrationViewModelTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val covers = CoverStorage(instrumentation.targetContext)
    private val store = ViewModelStore()
    private val models = mutableListOf<RegistrationViewModel>()

    @After
    fun tearDown() =
        runBlocking {
            instrumentation.runOnMainSync { store.clear() }
            withTimeout(5_000) {
                models.forEach { it.viewModelScope.coroutineContext[Job]?.join() }
            }
        }

    @Test
    fun changedInputIsPublishedAndRestoredFromSavedState() =
        runBlocking {
            val saved = SavedStateHandle()
            val model = createModel(saved)
            var draft: ArrayList<String>? = null
            instrumentation.runOnMainSync {
                model.onAction(RegistrationAction.TitleChanged("작성 중인 작품"))
                draft = saved["registrationDraft"]
            }
            val changed = withTimeout(5_000) { model.state.first { it.titleEdited } }
            assertEquals("작성 중인 작품", changed.title)

            val restored = createModel(SavedStateHandle(mapOf("registrationDraft" to requireNotNull(draft))))
            assertEquals(changed, restored.state.value)
        }

    @Test
    fun restoredCoverIsPublishedAndClearedWhenDiscardIsConfirmed() =
        runBlocking {
            val fileName = "${UUID.randomUUID()}.jpg"
            val file = requireNotNull(covers.fileFor(fileName))
            val directory = requireNotNull(file.parentFile)
            check(directory.isDirectory || directory.mkdirs())
            assertTrue(file.createNewFile())
            val saved =
                SavedStateHandle(
                    mapOf(
                        "selectedCover" to fileName,
                        "registrationDraft" to RegistrationUiState(title = "임시 작품").toSavedValues(),
                    ),
                )
            val model = createModel(saved)
            assertEquals(file, model.coverFile.value)

            instrumentation.runOnMainSync { model.onAction(RegistrationAction.RequestClose) }
            assertTrue(model.state.value.showDiscardConfirmation)
            assertFalse(model.closed.value)
            instrumentation.runOnMainSync { model.onAction(RegistrationAction.ConfirmClose) }
            withTimeout(5_000) {
                model.closed.first { it }
                model.coverFile.first { it == null }
            }
            assertTrue(model.closing.value)
            assertFalse(model.coverLoading.value)
            assertFalse(file.exists())
            instrumentation.runOnMainSync {
                assertNull(saved.get<String>("selectedCover"))
                assertNull(saved.get<ArrayList<String>>("registrationDraft"))
            }
        }

    private fun createModel(saved: SavedStateHandle): RegistrationViewModel {
        lateinit var model: RegistrationViewModel
        instrumentation.runOnMainSync {
            model = RegistrationViewModel(covers, saved)
            store.put(models.size.toString(), model)
            models += model
        }
        return model
    }
}
