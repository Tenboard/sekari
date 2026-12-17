package io.github.sekari.data.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.sekari.data.metadata.WorkMetadataLookup
import io.github.sekari.data.repository.ApkDownloadRepository
import io.github.sekari.data.repository.ApkDownloadRepositoryImpl
import io.github.sekari.data.repository.AppUpdateRepository
import io.github.sekari.data.repository.AppUpdateRepositoryImpl
import io.github.sekari.data.repository.CoverRepository
import io.github.sekari.data.repository.CoverRepositoryImpl
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.data.repository.LibraryRepositoryImpl
import io.github.sekari.data.repository.ReadingHistoryRepository
import io.github.sekari.data.repository.ReadingHistoryRepositoryImpl
import io.github.sekari.data.repository.WorkDeletionRepository
import io.github.sekari.data.repository.WorkDeletionRepositoryImpl
import io.github.sekari.data.repository.WorkMergeRepository
import io.github.sekari.data.repository.WorkMergeRepositoryImpl
import io.github.sekari.data.repository.WorkMetadataRepository
import io.github.sekari.settings.AppUpdateSettingsRepository
import io.github.sekari.settings.AppUpdateSettingsRepositoryImpl
import io.github.sekari.settings.HistorySettingsRepository
import io.github.sekari.settings.HistorySettingsRepositoryImpl
import io.github.sekari.settings.PlatformPrioritySettingsRepository
import io.github.sekari.settings.PlatformPrioritySettingsRepositoryImpl
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal abstract class DataModule {
    @Binds
    @Singleton
    abstract fun bindApkDownloadRepository(repository: ApkDownloadRepositoryImpl): ApkDownloadRepository

    @Binds
    @Singleton
    abstract fun bindAppUpdateRepository(repository: AppUpdateRepositoryImpl): AppUpdateRepository

    @Binds
    abstract fun bindAppUpdateSettingsRepository(repository: AppUpdateSettingsRepositoryImpl): AppUpdateSettingsRepository

    @Binds
    @Singleton
    abstract fun bindCoverRepository(repository: CoverRepositoryImpl): CoverRepository

    @Binds
    @Singleton
    abstract fun bindLibraryRepository(repository: LibraryRepositoryImpl): LibraryRepository

    @Binds
    abstract fun bindReadingHistoryRepository(repository: ReadingHistoryRepositoryImpl): ReadingHistoryRepository

    @Binds
    abstract fun bindWorkDeletionRepository(repository: WorkDeletionRepositoryImpl): WorkDeletionRepository

    @Binds
    abstract fun bindWorkMergeRepository(repository: WorkMergeRepositoryImpl): WorkMergeRepository

    @Binds
    abstract fun bindWorkMetadataRepository(repository: WorkMetadataLookup): WorkMetadataRepository

    @Binds
    abstract fun bindHistorySettingsRepository(repository: HistorySettingsRepositoryImpl): HistorySettingsRepository

    @Binds
    @Singleton
    abstract fun bindPlatformPrioritySettingsRepository(
        repository: PlatformPrioritySettingsRepositoryImpl,
    ): PlatformPrioritySettingsRepository
}
