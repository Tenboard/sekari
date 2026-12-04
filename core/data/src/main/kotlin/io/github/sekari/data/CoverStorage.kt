package io.github.sekari.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

@Singleton
class CoverStorage @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val resolver = context.contentResolver
    private val directory = registrationCoverDirectory(context.cacheDir)
    private val cacheDirectory = context.cacheDir
    private val savedDirectory = File(context.filesDir, "covers")
    private var startupCoverNames: List<String>? = null

    // Capture once, before this process creates its first saved file, even if the writer runs first.
    @Synchronized
    private fun snapshotSavedCoverNames(): List<String> {
        startupCoverNames?.let { return it }
        val files = savedDirectory.listFiles { file -> isValidFileName(file.name) && file.isFile }
        if (files == null && savedDirectory.exists()) Log.w("CoverStorage", "저장된 표지 목록을 읽지 못했습니다.")
        return files.orEmpty().map { it.name }.also { startupCoverNames = it }
    }

    @Synchronized
    internal fun takeStartupCoverNames(): List<String> = snapshotSavedCoverNames().also { startupCoverNames = emptyList() }

    internal suspend fun deleteStaleTemporaryCovers() =
        withContext(Dispatchers.IO) {
            for (file in directory.listFiles().orEmpty()) {
                if (isValidFileName(file.name) && file.isFile && !file.delete() && file.exists()) {
                    Log.w("CoverStorage", "이전 임시 표지를 삭제하지 못했습니다.")
                }
            }
        }

    suspend fun importCover(uri: Uri): String {
        require(uri.scheme == "content") { "사진 선택기로 이미지를 선택해 주세요." }
        var destination: File? = null
        try {
            return withContext(Dispatchers.IO) {
                val source = File.createTempFile("cover-", ".tmp", cacheDirectory)
                val bitmaps = mutableSetOf<Bitmap>()
                try {
                    resolver.openInputStream(uri)?.use { copyCover(it, source) } ?: throw IOException("이미지를 읽을 수 없습니다.")
                    val decoded = decode(source, 768).also { bitmaps += it }
                    val matrix =
                        Matrix().apply {
                            val orientation =
                                try {
                                    ExifInterface(source.absolutePath).getAttributeInt(
                                        ExifInterface.TAG_ORIENTATION,
                                        ExifInterface.ORIENTATION_NORMAL,
                                    )
                                } catch (_: IOException) {
                                    ExifInterface.ORIENTATION_NORMAL
                                }
                            when (orientation) {
                                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                                    setScale(-1f, 1f)
                                }

                                ExifInterface.ORIENTATION_ROTATE_180 -> {
                                    setRotate(180f)
                                }

                                ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                                    setScale(1f, -1f)
                                }

                                ExifInterface.ORIENTATION_TRANSPOSE -> {
                                    setRotate(90f)
                                    postScale(-1f, 1f)
                                }

                                ExifInterface.ORIENTATION_ROTATE_90 -> {
                                    setRotate(90f)
                                }

                                ExifInterface.ORIENTATION_TRANSVERSE -> {
                                    setRotate(-90f)
                                    postScale(-1f, 1f)
                                }

                                ExifInterface.ORIENTATION_ROTATE_270 -> {
                                    setRotate(-90f)
                                }
                            }
                        }
                    val oriented =
                        Bitmap
                            .createBitmap(
                                decoded,
                                0,
                                0,
                                decoded.width,
                                decoded.height,
                                matrix,
                                true,
                            ).also { bitmaps += it }
                    // Re-encoding removes private EXIF metadata and makes transparent covers readable.
                    val opaque =
                        createBitmap(oriented.width, oriented.height)
                            .also { bitmaps += it }
                    Canvas(opaque).apply {
                        drawColor(Color.WHITE)
                        drawBitmap(oriented, 0f, 0f, null)
                    }
                    check(directory.mkdirs() || directory.isDirectory) { "표지 저장 공간을 만들 수 없습니다." }
                    val output = File(directory, "${UUID.randomUUID()}.jpg")
                    destination = output
                    output.outputStream().use {
                        check(opaque.compress(Bitmap.CompressFormat.JPEG, 90, it)) { "표지를 저장할 수 없습니다." }
                    }
                    currentCoroutineContext().ensureActive()
                    output.name
                } finally {
                    bitmaps.forEach { it.recycle() }
                    source.delete()
                }
            }
        } catch (error: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) { destination?.delete() }
            throw error
        }
    }

    fun fileFor(fileName: String): File? = if (isValidFileName(fileName)) File(directory, fileName) else null

    suspend fun persistCover(preview: File): String {
        var created: File? = null
        try {
            return withContext(Dispatchers.IO) {
                val source = preview.canonicalFile
                require(isValidFileName(preview.name) && source == File(directory.canonicalFile, preview.name) && source.isFile) {
                    "선택한 표지 파일을 찾을 수 없습니다."
                }
                snapshotSavedCoverNames()
                check(savedDirectory.mkdirs() || savedDirectory.isDirectory) { "표지 저장 공간을 만들 수 없습니다." }
                val target = File(savedDirectory, "${UUID.randomUUID()}.${source.extension}")
                check(target.createNewFile()) { "새 표지 파일을 만들 수 없습니다." }
                created = target
                source.inputStream().use { copyCover(it, target) }
                currentCoroutineContext().ensureActive()
                target.name
            }
        } catch (error: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) { created?.delete() }
            throw error
        }
    }

    fun savedFileFor(fileName: String): File? = if (isValidFileName(fileName)) File(savedDirectory, fileName) else null

    suspend fun copySavedCover(fileName: String): String? {
        var created: File? = null
        try {
            return withContext(Dispatchers.IO) {
                val source = savedFileFor(fileName)?.takeIf { it.isFile } ?: return@withContext null
                check(directory.mkdirs() || directory.isDirectory) { "표지 저장 공간을 만들 수 없습니다." }
                val target = File(directory, "${UUID.randomUUID()}.${source.extension}")
                check(target.createNewFile()) { "새 표지 파일을 만들 수 없습니다." }
                created = target
                source.inputStream().use { copyCover(it, target) }
                currentCoroutineContext().ensureActive()
                target.name
            }
        } catch (error: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) { created?.delete() }
            throw error
        }
    }

    private suspend fun copyCover(
        input: InputStream,
        target: File,
    ) {
        val context = currentCoroutineContext()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        target.outputStream().use { output ->
            while (true) {
                context.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= MAX_INPUT_BYTES) { "표지는 20MB 이하의 이미지로 선택해 주세요." }
                output.write(buffer, 0, count)
            }
        }
        require(total > 0) { "표지 파일이 비어 있습니다." }
    }

    suspend fun delete(fileName: String) = deleteFile(fileFor(fileName))

    suspend fun deleteSavedCover(fileName: String) = deleteFile(savedFileFor(fileName))

    private suspend fun deleteFile(file: File?) =
        withContext(Dispatchers.IO) {
            requireNotNull(file) { "올바르지 않은 표지 파일 이름입니다." }
            check(file.delete() || !file.exists()) { "표지 파일을 지우지 못했습니다." }
        }

    private fun decode(
        file: File,
        maxSize: Int,
    ): Bitmap {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        require(
            options.outWidth in 1..MAX_DIMENSION && options.outHeight in 1..MAX_DIMENSION &&
                options.outWidth.toLong() * options.outHeight <= MAX_PIXELS,
        ) { "표지로 사용할 수 없는 이미지입니다. 다른 이미지를 선택해 주세요." }
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / sample > maxSize * 2) sample *= 2
        val bitmap =
            requireNotNull(
                BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    },
                ),
            ) { "손상되었거나 지원하지 않는 이미지입니다." }
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxSize) return bitmap
        val scale = maxSize.toFloat() / longest
        return try {
            bitmap.scale(
                (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                (bitmap.height * scale).roundToInt().coerceAtLeast(1),
                true,
            )
        } finally {
            bitmap.recycle()
        }
    }

    companion object {
        private val FILE_NAME = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|png|webp)")
        private const val MAX_INPUT_BYTES = 20L * 1024 * 1024
        private const val MAX_PIXELS = 80_000_000L
        private const val MAX_DIMENSION = 20_000

        internal fun isValidFileName(fileName: String): Boolean = FILE_NAME.matches(fileName)
    }
}

internal fun registrationCoverDirectory(cacheDirectory: File) = File(cacheDirectory, "registration-covers")
