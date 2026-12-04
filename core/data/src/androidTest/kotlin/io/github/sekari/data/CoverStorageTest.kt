package io.github.sekari.data

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import io.github.sekari.data.metadata.LocalMetadataServer
import io.github.sekari.data.repository.CoverRepositoryImpl
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class CoverStorageTest {
    private lateinit var root: File
    private lateinit var source: File
    private lateinit var context: Context
    private lateinit var storage: CoverStorage
    private val uri = Uri.parse("content://cover-test/image")

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        root = File(app.cacheDir, "cover-test-${UUID.randomUUID()}").apply { mkdirs() }
        source = File(root, "source.jpg")
        val provider =
            object : ContentProvider() {
                override fun onCreate() = true

                override fun getType(uri: Uri) = "image/jpeg"

                override fun openFile(
                    uri: Uri,
                    mode: String,
                ): ParcelFileDescriptor {
                    require(uri == this@CoverStorageTest.uri && mode == "r")
                    return ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
                }

                override fun query(
                    uri: Uri,
                    projection: Array<out String>?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                    sortOrder: String?,
                ): Cursor? = null

                override fun insert(
                    uri: Uri,
                    values: ContentValues?,
                ): Uri? = null

                override fun delete(
                    uri: Uri,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ) = 0

                override fun update(
                    uri: Uri,
                    values: ContentValues?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                ) = 0
            }
        val resolver = ContentResolver.wrap(provider)
        context = object : ContextWrapper(app) {
            override fun getContentResolver() = resolver

            override fun getCacheDir() = File(root, "temporary").apply { mkdirs() }

            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
        }
        storage = CoverStorage(context)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun firstTemporaryCoverWriteRemovesPreviousProcessFilesAndKeepsCurrentCopies() =
        runBlocking {
            val abandoned = requireNotNull(storage.fileFor("${UUID.randomUUID()}.jpg"))
            requireNotNull(abandoned.parentFile).mkdirs()
            abandoned.writeText("previous draft")
            val unmanaged = File(abandoned.parentFile, "unmanaged.png").apply { writeText("keep") }
            val bitmap = Bitmap.createBitmap(8, 6, Bitmap.Config.ARGB_8888)
            source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            bitmap.recycle()

            LocalMetadataServer().use { server ->
                fun newProcessRepository() = CoverRepositoryImpl(CoverStorage(context), server.coverLoader(context.cacheDir))

                val importing = newProcessRepository()
                val imported = requireNotNull(importing.fileFor(importing.importCover(uri)))
                assertFalse(abandoned.exists())
                val savedName = importing.persistCover(imported)
                val expected = imported.readBytes()

                val downloading = newProcessRepository()
                val saved = requireNotNull(downloading.savedFileFor(savedName))
                assertArrayEquals(expected, saved.readBytes())
                assertTrue(imported.isFile)
                server.image(byteArrayOf(1, 2, 3))
                val preview = requireNotNull(downloading.loadPreview("https://img.ridicdn.net/cover/test"))
                assertFalse(imported.exists())

                val copying = newProcessRepository()
                val copies = List(4) {
                    async(Dispatchers.Default) { requireNotNull(copying.copySavedCover(savedName)) }
                }.awaitAll()
                assertFalse(preview.exists())
                assertEquals(copies.size, copies.distinct().size)
                val nextImport = copying.importCover(uri)
                assertTrue(requireNotNull(copying.fileFor(nextImport)).isFile)
                for (copy in copies) assertArrayEquals(expected, requireNotNull(copying.fileFor(copy)).readBytes())
                assertArrayEquals(expected, saved.readBytes())
                assertEquals("keep", unmanaged.readText())
            }
        }

    @Test
    fun importedCoverSurvivesSourceDeletionAndNormalizesOrientationAndMetadata() =
        runBlocking {
            val original = Bitmap.createBitmap(1600, 800, Bitmap.Config.ARGB_8888)
            original.eraseColor(Color.RED)
            source.outputStream().use { original.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            original.recycle()
            ExifInterface(source.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                setAttribute(ExifInterface.TAG_USER_COMMENT, "private source metadata")
                saveAttributes()
            }

            val name = storage.importCover(uri)
            assertEquals(UUID.fromString(name.removeSuffix(".jpg")).toString() + ".jpg", name)
            assertTrue(source.delete())
            val stored = requireNotNull(storage.fileFor(name))
            assertEquals(File(root, "temporary/registration-covers/$name"), stored)
            assertTrue(stored.exists())
            assertNull(ExifInterface(stored.absolutePath).getAttribute(ExifInterface.TAG_USER_COMMENT))
            val cover = requireNotNull(BitmapFactory.decodeFile(stored.absolutePath))
            assertEquals(384, cover.width)
            assertEquals(768, cover.height)
            cover.recycle()
            assertTrue(File(root, "temporary").listFiles().orEmpty().none { it.isFile })

            val expectedBytes = stored.readBytes()
            val savedName = storage.persistCover(stored)
            storage.delete(name)
            assertFalse(stored.exists())
            assertEquals(stored, storage.fileFor(name))
            val saved = requireNotNull(CoverStorage(context).savedFileFor(savedName))
            assertEquals(File(context.filesDir, "covers/$savedName"), saved)
            assertEquals("jpg", saved.extension)
            assertArrayEquals(expectedBytes, saved.readBytes())
        }

    @Test
    @SdkSuppress(minSdkVersion = 30)
    fun linkPreviewCopiesKeepTheirOriginalFormatsAndOpenAfterCacheCleanup() =
        runBlocking {
            val formats = mapOf("png" to Bitmap.CompressFormat.PNG, "webp" to Bitmap.CompressFormat.WEBP_LOSSLESS)
            for ((extension, format) in formats) {
                val preview = requireNotNull(storage.fileFor("${UUID.randomUUID()}.$extension"))
                preview.parentFile?.mkdirs()
                val bitmap = Bitmap.createBitmap(8, 6, Bitmap.Config.ARGB_8888)
                preview.outputStream().use { assertTrue(bitmap.compress(format, 100, it)) }
                bitmap.recycle()
                val bytes = preview.readBytes()
                val first = storage.persistCover(preview)
                val second = storage.persistCover(preview)
                assertNotEquals(first, second)
                storage.delete(preview.name)
                val reopened = CoverStorage(context)
                for (name in listOf(first, second)) {
                    val saved = requireNotNull(reopened.savedFileFor(name))
                    assertEquals(extension, saved.extension)
                    assertArrayEquals(bytes, saved.readBytes())
                    val decoded = requireNotNull(BitmapFactory.decodeFile(saved.absolutePath))
                    assertEquals(8, decoded.width)
                    assertEquals(6, decoded.height)
                    decoded.recycle()
                }
                reopened.deleteSavedCover(first)
                assertFalse(requireNotNull(reopened.savedFileFor(first)).exists())
                assertTrue(requireNotNull(reopened.savedFileFor(second)).isFile)
            }
        }

    @Test
    fun savedCoverCopiesAreIndependentAndNeverDeleteTheOriginal() =
        runBlocking {
            val preview = requireNotNull(storage.fileFor("${UUID.randomUUID()}.png"))
            preview.parentFile?.mkdirs()
            val bitmap = Bitmap.createBitmap(8, 6, Bitmap.Config.ARGB_8888)
            preview.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            val name = storage.persistCover(preview)
            val original = requireNotNull(storage.savedFileFor(name))
            val bytes = original.readBytes()
            storage.delete(preview.name)

            val first = requireNotNull(storage.copySavedCover(name))
            val second = requireNotNull(storage.copySavedCover(name))
            assertNotEquals(name, first)
            assertNotEquals(first, second)
            assertArrayEquals(bytes, requireNotNull(storage.fileFor(first)).readBytes())
            storage.delete(first)
            storage.delete(second)
            assertArrayEquals(bytes, original.readBytes())
        }

    @Test
    fun missingInvalidAndEmptySavedCoversLeaveNoRegistrationCopies() =
        runBlocking {
            assertNull(storage.copySavedCover("../outside.png"))
            assertNull(storage.copySavedCover("${UUID.randomUUID()}.png"))
            val name = "${UUID.randomUUID()}.png"
            val original = requireNotNull(storage.savedFileFor(name))
            original.parentFile?.mkdirs()
            original.writeBytes(byteArrayOf())
            expectInvalid { storage.copySavedCover(name) }
            assertNoImportedFiles()
            assertTrue(original.isFile)
        }

    @Test
    fun invalidPreviewsLeaveNoSavedFiles() {
        val preview = requireNotNull(storage.fileFor("${UUID.randomUUID()}.png"))
        preview.parentFile?.mkdirs()
        val outside = File(root, preview.name).apply { writeText("outside") }
        val empty = requireNotNull(storage.fileFor("${UUID.randomUUID()}.webp")).apply { createNewFile() }
        val invalidName = File(preview.parent, "other.png").apply { writeText("unmanaged") }
        for (invalid in listOf(preview, outside, empty, invalidName)) {
            assertThrows(IllegalArgumentException::class.java) { runBlocking { storage.persistCover(invalid) } }
            assertTrue(File(context.filesDir, "covers").listFiles().orEmpty().isEmpty())
        }
        assertNull(storage.savedFileFor("../${preview.name}"))
        assertEquals("outside", outside.readText())
        assertTrue(empty.isFile)
    }

    @Test
    fun cancellationBeforeDeliveryDeletesOnlyTheNewCopy() =
        runBlocking {
            val preview = requireNotNull(storage.fileFor("${UUID.randomUUID()}.png"))
            preview.parentFile?.mkdirs()
            preview.writeBytes(byteArrayOf(1, 2, 3))
            val first = storage.persistCover(preview)
            val caller = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
            val delivery = CountDownLatch(1)
            val dispatcher = object : CoroutineDispatcher() {
                override fun dispatch(
                    context: CoroutineContext,
                    block: Runnable,
                ) {
                    caller.dispatch(context, block)
                    delivery.countDown()
                }
            }
            val allowCopy = CountDownLatch(1)
            val gatedPreview = object : File(preview.path) {
                override fun getCanonicalFile(): File {
                    check(allowCopy.await(5, TimeUnit.SECONDS))
                    return super.getCanonicalFile()
                }
            }
            val request = async(dispatcher, start = CoroutineStart.UNDISPATCHED) { storage.persistCover(gatedPreview) }
            allowCopy.countDown()
            try {
                assertTrue(delivery.await(5, TimeUnit.SECONDS))
                assertEquals(2, File(context.filesDir, "covers").listFiles().orEmpty().size)
            } finally {
                request.cancelAndJoin()
            }
            assertEquals(listOf(first), File(context.filesDir, "covers").list().orEmpty().toList())
            assertTrue(preview.isFile)
        }

    @Test
    fun corruptAndOversizedImagesDoNotLeaveCopiedFiles() =
        runBlocking {
            source.writeText("This is not an image")
            expectInvalid { storage.importCover(uri) }
            assertNoImportedFiles()

            RandomAccessFile(source, "rw").use { it.setLength(20L * 1024 * 1024 + 1) }
            expectInvalid { storage.importCover(uri) }
            assertNoImportedFiles()
        }

    @Test
    fun nonContentUrisAndPathTraversalAreRejected() =
        runBlocking {
            val outside =
                File(root, "temporary/private.txt").apply {
                    parentFile?.mkdirs()
                    writeText("keep")
                }
            expectInvalid { storage.importCover(Uri.fromFile(outside)) }
            assertNull(storage.fileFor("../private.txt"))
            expectInvalid { storage.delete("../private.txt") }
            expectInvalid { storage.deleteSavedCover("../private.txt") }
            assertEquals("keep", outside.readText())
        }

    private fun assertNoImportedFiles() {
        assertTrue(File(root, "temporary/registration-covers").listFiles().orEmpty().isEmpty())
        assertTrue(File(root, "temporary").listFiles().orEmpty().none { it.isFile })
    }

    private suspend fun expectInvalid(block: suspend () -> Unit) {
        var rejected = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("Invalid image input must be rejected", rejected)
    }
}
