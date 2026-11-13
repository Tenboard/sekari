package io.github.sekari.ui

import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.sekari.data.CoverStorage
import io.github.sekari.data.LibraryRepository
import io.github.sekari.settings.ThemeMode
import io.github.sekari.settings.ThemeSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LibraryViewModel
    @Inject
    constructor(
        private val repository: LibraryRepository,
        private val themeSettings: ThemeSettings,
        private val covers: CoverStorage,
        private val saved: SavedStateHandle,
    ) : ViewModel() {
        private var coverImport: Job? = null
        private var coverRequest = 0
        var registrationVisible by mutableStateOf(saved["coverRegistrationVisible"] ?: false)
            private set
        var coverFileName by mutableStateOf<String?>(saved["selectedCover"])
            private set
        var coverLoading by mutableStateOf(false)
            private set
        var message by mutableStateOf<String?>(null)
            private set
        var loading by mutableStateOf(true)
            private set
        var loadError by mutableStateOf<String?>(null)
            private set
        var search by mutableStateOf(saved["search"] ?: "")
            private set

        val entries =
            repository.entries
                .onEach { loading = false }
                .catch {
                    loading = false
                    loadError = "서재를 불러오지 못했습니다. 앱을 다시 열어 주세요."
                }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        val theme =
            themeSettings.theme
                .catch {
                    notify("테마 설정을 읽지 못해 시스템 설정을 사용합니다.")
                    emit(ThemeMode.SYSTEM)
                }.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

        fun showRegistration(visible: Boolean) {
            registrationVisible = visible
            saved["coverRegistrationVisible"] = visible
            if (!visible) {
                coverRequest++
                coverImport?.cancel()
                coverLoading = false
                val previous = coverFileName
                coverFileName = null
                saved["selectedCover"] = null
                discardCover(previous)
            }
        }

        fun selectCover(uri: Uri) {
            if (coverLoading || !registrationVisible) return
            val request = ++coverRequest
            coverLoading = true
            coverImport =
                viewModelScope.launch {
                    try {
                        val imported = covers.importCover(uri)
                        if (request != coverRequest) {
                            covers.delete(imported)
                            return@launch
                        }
                        val previous = coverFileName
                        coverFileName = imported
                        saved["selectedCover"] = imported
                        discardCover(previous)
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        notify("표지를 읽지 못했습니다. 20MB 이하의 다른 이미지를 선택해 주세요.")
                    } finally {
                        if (request == coverRequest) coverLoading = false
                    }
                }
        }

        private fun discardCover(fileName: String?) {
            if (fileName == null) return
            viewModelScope.launch {
                try {
                    covers.delete(fileName)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    Log.w("Sekari", "Temporary cover cleanup failed", error)
                }
            }
        }

        fun search(value: String) {
            search = value.take(500)
            saved["search"] = search
        }

        fun setTheme(mode: ThemeMode) {
            viewModelScope.launch {
                try {
                    themeSettings.setTheme(mode)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    notify("테마 설정을 저장하지 못했습니다. 다시 시도해 주세요.")
                }
            }
        }

        fun notify(value: String) {
            message = value
        }

        fun clearMessage() {
            message = null
        }
    }
