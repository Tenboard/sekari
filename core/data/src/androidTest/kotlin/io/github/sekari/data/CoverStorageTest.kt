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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class CoverStorageTest {
    private lateinit var root: File
    private lateinit var source: File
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
        storage =
            CoverStorage(
                object : ContextWrapper(app) {
                    override fun getContentResolver() = resolver

                    override fun getCacheDir() = File(root, "temporary").apply { mkdirs() }
                },
            )
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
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

            storage.delete(name)
            assertFalse(stored.exists())
            assertEquals(stored, storage.fileFor(name))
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
