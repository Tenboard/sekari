package io.github.sekari.data.repository

import android.net.Uri
import java.io.File

interface CoverRepository {
    suspend fun importCover(uri: Uri): String

    fun fileFor(fileName: String): File?

    suspend fun persistCover(preview: File): String

    fun savedFileFor(fileName: String): File?

    suspend fun copySavedCover(fileName: String): String?

    suspend fun delete(fileName: String)

    suspend fun deleteSavedCover(fileName: String)

    suspend fun loadPreview(url: String): File?
}
