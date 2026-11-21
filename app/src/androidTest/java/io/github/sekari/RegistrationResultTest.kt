package io.github.sekari

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Color
import android.provider.MediaStore
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.intent.IntentStubberRegistry
import io.github.sekari.data.CoverStorage
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class RegistrationResultTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val title = "등록 검증 ${UUID.randomUUID()}"
    private val draftFiles = mutableListOf<File>()
    private val databaseFile get() = context.getDatabasePath("sekari.db")

    @Test
    fun aWorkWithOnlyATitleAndCoverAppearsInTheShelf() {
        compose.onNodeWithTag("addBook").performClick()
        compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
        pickCover(Color.RED)
        compose.onNodeWithTag("registerBook").performScrollTo().performClick()

        awaitShelfCover { pixel -> Color.red(pixel) > 240 && Color.green(pixel) < 10 && Color.blue(pixel) < 10 }
    }

    @Test
    fun missingPreviewKeepsTheFormAndPickingAnotherCoverReturnsToLibrary() {
        val author = "직접 입력한 작가"
        val link = "https://ridibooks.com/books/1019109406"
        compose.onNodeWithTag("addBook").performClick()
        compose.onNodeWithTag("registrationTitle").performScrollTo().performTextReplacement(title)
        compose.onNodeWithTag("registrationAuthor").performScrollTo().performTextReplacement(author)
        compose.onNodeWithTag("platform-1").performScrollTo().performClick()
        compose.onNodeWithTag("platform-1-RIDI").performClick()
        compose.onNodeWithTag("link-1").performScrollTo().performTextReplacement(link)
        val firstPreview = pickCover(Color.RED)
        val firstBytes = firstPreview.readBytes()
        assertTrue(firstPreview.delete())

        val register = compose.onNodeWithTag("registerBook")
        register.performScrollTo().assertIsEnabled().performClick()
        val copyFailure = "등록 화면의 표지 파일을 찾을 수 없습니다."
        assertSnackbar(copyFailure)
        register.performScrollTo()
        val buttonBounds = register.fetchSemanticsNode().boundsInRoot
        val errorBounds = compose.onNodeWithText(copyFailure).fetchSemanticsNode().boundsInRoot
        assertTrue("실패 안내가 등록 버튼을 가립니다.", buttonBounds.bottom <= errorBounds.top)
        compose.onNodeWithTag("tab-LIBRARY").assertDoesNotExist()
        compose.onNodeWithTag("registrationTitle").assertTextContains(title)
        compose.onNodeWithTag("registrationAuthor").assertTextContains(author)
        compose.onNodeWithTag("link-1").assertTextContains(link)
        register.assertIsEnabled()
        SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            assertTrue(savedCovers(db).isEmpty())
        }

        val replacement = pickCover(Color.BLUE).readBytes()
        assertFalse(firstBytes.contentEquals(replacement))
        register.performScrollTo().assertIsEnabled().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("tab-LIBRARY").fetchSemanticsNodes().isNotEmpty() }
        assertSnackbar("새 작품을 등록했어요.")
        compose.onNodeWithTag("tab-LIBRARY").assertIsDisplayed()
        compose.onNodeWithTag("registrationForm").assertDoesNotExist()
        val saved = SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            requireNotNull(CoverStorage(context).savedFileFor(savedCovers(db).single()))
        }
        assertArrayEquals(replacement, saved.readBytes())

        val blueCover = { pixel: Int -> Color.blue(pixel) > 240 && Color.red(pixel) < 10 && Color.green(pixel) < 10 }
        awaitShelfCover(blueCover)
        compose.activityRule.scenario.recreate()
        awaitShelfCover(blueCover)

        assertTrue(saved.delete())
        compose.activityRule.scenario.recreate()
        val placeholderColors = setOf(
            lightColorScheme().surfaceContainerHigh.toArgb(),
            darkColorScheme().surfaceContainerHigh.toArgb(),
        )
        awaitShelfCover { it in placeholderColors }
    }

    private fun awaitShelfCover(matches: (Int) -> Boolean) {
        compose.waitUntil(5_000) {
            val cards = compose.onAllNodesWithContentDescription(title, substring = true).fetchSemanticsNodes()
            if (cards.isEmpty()) return@waitUntil false
            val card = compose.onNodeWithContentDescription(title, substring = true).captureToImage().asAndroidBitmap()
            matches(card.getPixel(card.width / 4, card.height / 5))
        }
    }

    private fun assertSnackbar(message: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(message).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(message).assertIsDisplayed()
    }

    private fun pickCover(color: Int): File {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "sekari-test-${UUID.randomUUID()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            val bitmap = Bitmap.createBitmap(40, 60, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(color)
                requireNotNull(resolver.openOutputStream(uri)).use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                bitmap.recycle()
            }
            val directory = File(context.cacheDir, "registration-covers")
            val existing = directory.listFiles().orEmpty().toSet()
            IntentStubberRegistry.load { intent ->
                if (intent.action == Intent.ACTION_OPEN_DOCUMENT) {
                    Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri))
                } else {
                    null
                }
            }
            try {
                compose.onNodeWithTag("pickCover").performClick()
                val manualCover = hasTestTag("pickCover") and isEnabled() and
                    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "직접 선택한 표지")
                compose.waitUntil(5_000) {
                    directory.listFiles().orEmpty().any { it !in existing && it.length() > 0 } &&
                        compose.onAllNodes(manualCover).fetchSemanticsNodes().isNotEmpty()
                }
                return (directory.listFiles().orEmpty().toSet() - existing).single().also(draftFiles::add)
            } finally {
                IntentStubberRegistry.reset()
            }
        } finally {
            resolver.delete(uri, null, null)
        }
    }

    private fun savedCovers(db: SQLiteDatabase): List<String> =
        db.rawQuery("SELECT coverFileName FROM works WHERE title = ?", arrayOf(title)).use { rows ->
            buildList { while (rows.moveToNext()) add(rows.getString(0)) }
        }

    @After
    fun removeTestRegistration() {
        draftFiles.forEach(File::delete)
        if (!databaseFile.isFile) return
        val coverNames = SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.beginTransaction()
            try {
                val names = savedCovers(db)
                val work = "SELECT id FROM works WHERE title = ?"
                val edition = "SELECT id FROM editions WHERE workId IN ($work)"
                db.delete("platform_links", "editionId IN ($edition)", arrayOf(title))
                db.delete("editions", "workId IN ($work)", arrayOf(title))
                db.delete("works", "title = ?", arrayOf(title))
                db.setTransactionSuccessful()
                names
            } finally {
                db.endTransaction()
            }
        }
        val storage = CoverStorage(context)
        coverNames.forEach { storage.savedFileFor(it)?.delete() }
    }
}
