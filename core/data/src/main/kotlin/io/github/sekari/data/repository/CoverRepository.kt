package io.github.sekari.data.repository

import android.net.Uri
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.metadata.CoverPreviewLoader
import java.io.File
import javax.inject.Inject

interface CoverRepository {
    suspend fun importCover(uri: Uri): String

    fun fileFor(fileName: String): File?

    suspend fun persistCover(preview: File): String

    fun savedFileFor(fileName: String): File?

    suspend fun delete(fileName: String)

    suspend fun deleteSavedCover(fileName: String)

    suspend fun loadPreview(url: String): File?
}

internal class CoverRepositoryImpl @Inject constructor(
    private val storage: CoverStorage,
    private val previewLoader: CoverPreviewLoader,
) : CoverRepository {
    override suspend fun importCover(uri: Uri): String = storage.importCover(uri)

    override fun fileFor(fileName: String): File? = storage.fileFor(fileName)

    override suspend fun persistCover(preview: File): String = storage.persistCover(preview)

    override fun savedFileFor(fileName: String): File? = storage.savedFileFor(fileName)

    override suspend fun delete(fileName: String) = storage.delete(fileName)

    override suspend fun deleteSavedCover(fileName: String) = storage.deleteSavedCover(fileName)

    override suspend fun loadPreview(url: String): File? = previewLoader.load(url)
}
