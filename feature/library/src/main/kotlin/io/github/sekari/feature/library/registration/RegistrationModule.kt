package io.github.sekari.feature.library.registration

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent
import io.github.sekari.data.repository.WorkMetadataRepository

@Module
@InstallIn(ViewModelComponent::class)
internal object RegistrationModule {
    @Provides
    fun provideLookupRegistrationMetadataUseCase(repository: WorkMetadataRepository): LookupRegistrationMetadataUseCase =
        LookupRegistrationMetadataUseCase(repository)
}
