package io.github.sekari.data.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.sekari.data.repository.LibraryRepository
import io.github.sekari.data.repository.LibraryRepositoryImpl
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal abstract class DataModule {
    @Binds
    @Singleton
    abstract fun bindLibraryRepository(repository: LibraryRepositoryImpl): LibraryRepository
}
