package io.github.sekari.di

import android.os.Build
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.sekari.BuildConfig
import io.github.sekari.data.repository.AppUpdateRepository
import io.github.sekari.domain.usecase.CheckAppUpdateUseCase

@Module
@InstallIn(SingletonComponent::class)
object AppUpdateModule {
    @Provides
    fun provideCheckAppUpdateUseCase(repository: AppUpdateRepository): CheckAppUpdateUseCase =
        CheckAppUpdateUseCase(
            repository = repository,
            installedVersionCode = BuildConfig.VERSION_CODE,
            deviceSdk = Build.VERSION.SDK_INT,
        )
}
