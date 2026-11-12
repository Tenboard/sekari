package io.github.sekari

import android.app.Application
import io.github.sekari.data.LibraryDatabase
import io.github.sekari.data.LibraryRepository
import io.github.sekari.settings.ThemeSettings

class SekariApplication : Application() {
    val repository by lazy { LibraryRepository(LibraryDatabase.create(this)) }
    val themeSettings by lazy { ThemeSettings(this) }
}
