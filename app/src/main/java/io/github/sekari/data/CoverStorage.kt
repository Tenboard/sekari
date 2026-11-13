package io.github.sekari.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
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
import java.util.UUID
import javax.inject.Inject
import kotlin.math.roundToInt

class CoverStorage
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val resolver = context.contentResolver
        private val directory = File(context.cacheDir, "registration-covers")
        private val cacheDirectory = context.cacheDir

        suspend fun importCover(uri: Uri): String {
            require(uri.scheme == "content") { "사진 선택기로 이미지를 선택해 주세요." }
            var destination: File? = null
            try {
                return withContext(Dispatchers.IO) {
                    val source = File.createTempFile("cover-", ".tmp", cacheDirectory)
                    val bitmaps = mutableSetOf<Bitmap>()
                    try {
                        resolver.openInputStream(uri)?.use { input ->
                            source.outputStream().use { output ->
                                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                var total = 0L
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    require(total <= MAX_INPUT_BYTES) { "표지는 20MB 이하의 이미지로 선택해 주세요." }
                                    output.write(buffer, 0, count)
                                }
                            }
                        } ?: throw IOException("이미지를 읽을 수 없습니다.")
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
                        check(directory.isDirectory || directory.mkdirs()) { "표지 저장 공간을 만들 수 없습니다." }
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

        suspend fun load(fileName: String): Bitmap? =
            withContext(Dispatchers.IO) {
                if (!FILE_NAME.matches(fileName)) return@withContext null
                try {
                    decode(File(directory, fileName), 512)
                } catch (_: IllegalArgumentException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            }

        suspend fun delete(fileName: String) =
            withContext(Dispatchers.IO) {
                require(FILE_NAME.matches(fileName)) { "올바르지 않은 표지 파일 이름입니다." }
                val file = File(directory, fileName)
                check(!file.exists() || file.delete()) { "표지 파일을 지우지 못했습니다." }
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
            private val FILE_NAME = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg")
            private const val MAX_INPUT_BYTES = 20L * 1024 * 1024
            private const val MAX_PIXELS = 80_000_000L
            private const val MAX_DIMENSION = 20_000
        }
    }
