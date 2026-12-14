package com.kidguard.app.di

import com.kidguard.app.data.repository.AuthRepositoryImpl
import com.kidguard.app.data.repository.BlockedLinksRepositoryImpl
import com.kidguard.app.data.repository.IntruderLogRepositoryImpl
import com.kidguard.app.data.repository.LockedAppsRepositoryImpl
import com.kidguard.app.data.repository.SettingsRepositoryImpl
import com.kidguard.app.domain.repository.AuthRepository
import com.kidguard.app.domain.repository.BlockedLinksRepository
import com.kidguard.app.domain.repository.IntruderLogRepository
import com.kidguard.app.domain.repository.LockedAppsRepository
import com.kidguard.app.domain.repository.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    @Singleton
    abstract fun bindLockedAppsRepository(impl: LockedAppsRepositoryImpl): LockedAppsRepository

    @Binds
    @Singleton
    abstract fun bindIntruderLogRepository(impl: IntruderLogRepositoryImpl): IntruderLogRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds
    @Singleton
    abstract fun bindBlockedLinksRepository(impl: BlockedLinksRepositoryImpl): BlockedLinksRepository
}
