package com.kidguard.app.di

import com.kidguard.app.core.system.accessibility.FailedUnlockAttemptHandler
import com.kidguard.app.core.system.camera.IntruderFailedAttemptHandler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class LockEngineModule {

    @Binds
    @Singleton
    abstract fun bindFailedUnlockAttemptHandler(
        impl: IntruderFailedAttemptHandler
    ): FailedUnlockAttemptHandler
}
