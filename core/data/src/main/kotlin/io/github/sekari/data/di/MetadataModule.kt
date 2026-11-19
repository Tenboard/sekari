package io.github.sekari.data.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.sekari.data.metadata.CoverPreviewLoader
import io.github.sekari.data.metadata.HtmlFetcher
import io.github.sekari.data.metadata.createMetadataHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object MetadataModule {
    private val client = createMetadataHttpClient()

    @Provides
    @Singleton
    fun provideHtmlFetcher(): HtmlFetcher = HtmlFetcher(client)

    @Provides
    @Singleton
    fun provideCoverPreviewLoader(): CoverPreviewLoader = CoverPreviewLoader(client)
}
