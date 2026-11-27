package io.github.sekari.feature.library.registration

import android.net.Uri
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.repository.CoverRepository
import java.io.File

internal class TestCoverRepository(
    private val storage: CoverStorage,
    private val loadCoverPreview: suspend (String) -> File? = { null },
) : CoverRepository {
    override suspend fun importCover(uri: Uri): String = storage.importCover(uri)

    override fun fileFor(fileName: String): File? = storage.fileFor(fileName)

    override suspend fun persistCover(preview: File): String = storage.persistCover(preview)

    override fun savedFileFor(fileName: String): File? = storage.savedFileFor(fileName)

    override suspend fun copySavedCover(fileName: String): String? = storage.copySavedCover(fileName)

    override suspend fun delete(fileName: String) = storage.delete(fileName)

    override suspend fun deleteSavedCover(fileName: String) = storage.deleteSavedCover(fileName)

    override suspend fun loadPreview(url: String): File? = loadCoverPreview(url)
}
