package io.github.sekari.data.repository

import android.net.Uri
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.metadata.CoverPreviewLoader
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import javax.inject.Inject

internal class CoverRepositoryImpl @Inject constructor(
    private val storage: CoverStorage,
    private val previewLoader: CoverPreviewLoader,
) : CoverRepository {
    private val cleanupMutex = Mutex()
    private var temporaryCoversPrepared = false

    // All temporary cover writers share this repository for the lifetime of the process.
    private suspend fun prepareTemporaryCovers() {
        cleanupMutex.withLock {
            if (!temporaryCoversPrepared) {
                storage.deleteStaleTemporaryCovers()
                temporaryCoversPrepared = true
            }
        }
    }

    override suspend fun importCover(uri: Uri): String {
        prepareTemporaryCovers()
        return storage.importCover(uri)
    }

    override fun fileFor(fileName: String): File? = storage.fileFor(fileName)

    override suspend fun persistCover(preview: File): String = storage.persistCover(preview)

    override fun savedFileFor(fileName: String): File? = storage.savedFileFor(fileName)

    override suspend fun copySavedCover(fileName: String): String? {
        prepareTemporaryCovers()
        return storage.copySavedCover(fileName)
    }

    override suspend fun delete(fileName: String) = storage.delete(fileName)

    override suspend fun deleteSavedCover(fileName: String) = storage.deleteSavedCover(fileName)

    override suspend fun loadPreview(url: String): File? {
        prepareTemporaryCovers()
        return previewLoader.load(url)
    }
}
