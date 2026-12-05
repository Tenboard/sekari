package io.github.sekari.data.repository

import android.content.Context
import androidx.room.Room
import io.github.sekari.data.LibraryDatabase
import java.io.Closeable

class InMemoryLibrary(
    context: Context,
) : Closeable {
    private val database = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
    val repository: LibraryRepository = LibraryRepositoryImpl(database)
    val history: ReadingHistoryRepository = ReadingHistoryRepositoryImpl(database)

    fun coverNames(title: String): List<String?> =
        database.openHelper.readableDatabase.query("SELECT coverFileName FROM works WHERE title = ?", arrayOf(title)).use { rows ->
            buildList { while (rows.moveToNext()) add(rows.getString(0)) }
        }

    override fun close() = database.close()
}
