package com.kidguard.app.di

import com.kidguard.app.core.security.CredentialKeyValueStore
import com.kidguard.app.core.security.KeystoreEncryptedCredentialStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SecurityModule {

    @Binds
    @Singleton
    abstract fun bindCredentialKeyValueStore(
        impl: KeystoreEncryptedCredentialStore
    ): CredentialKeyValueStore
}
