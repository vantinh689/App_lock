package com.kidguard.app.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.kidguard.app.data.local.datastore.AppLockPreferencesDataStore
import com.kidguard.app.data.local.db.AppLockDatabase
import com.kidguard.app.data.local.db.BlockedLinkDao
import com.kidguard.app.data.local.db.IntruderLogDao
import com.kidguard.app.data.local.db.LockedAppDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideAppLockDatabase(
        @ApplicationContext context: Context
    ): AppLockDatabase {
        return Room.databaseBuilder(
            context,
            AppLockDatabase::class.java,
            AppLockDatabase.DATABASE_NAME
        )
            .addMigrations(AppLockDatabase.MIGRATION_1_2, AppLockDatabase.MIGRATION_2_3)
            .build()
    }

    @Provides
    @Singleton
    fun provideBlockedLinkDao(database: AppLockDatabase): BlockedLinkDao =
        database.blockedLinkDao()

    @Provides
    @Singleton
    fun provideLockedAppDao(database: AppLockDatabase): LockedAppDao =
        database.lockedAppDao()

    @Provides
    @Singleton
    fun provideIntruderLogDao(database: AppLockDatabase): IntruderLogDao =
        database.intruderLogDao()

    @Provides
    @Singleton
    fun providePreferencesDataStore(
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher
    ): DataStore<Preferences> {
        return PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler(
                produceNewData = { emptyPreferences() }
            ),
            scope = CoroutineScope(ioDispatcher + SupervisorJob()),
            produceFile = {
                context.preferencesDataStoreFile(AppLockPreferencesDataStore.DATASTORE_FILE_NAME)
            }
        )
    }
}
