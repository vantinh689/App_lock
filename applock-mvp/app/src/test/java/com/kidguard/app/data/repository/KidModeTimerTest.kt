package com.kidguard.app.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kidguard.app.data.local.datastore.AppLockPreferencesDataStore
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KidModeTimerTest {
    @get:Rule val folder = TemporaryFolder()

    private fun TestScope.store() = AppLockPreferencesDataStore(
        PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("settings.preferences_pb")
        }
    )

    @Test fun expiredOnRestartIsOffEvenBeforeCleanup() = runTest {
        val data = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("restored.preferences_pb")
        }
        data.edit {
            it[booleanPreferencesKey("kid_mode_enabled")] = true
            it[longPreferencesKey("kid_mode_until_epoch_millis")] = 1L
        }
        val store = AppLockPreferencesDataStore(data)
        val restored = store.securityConfigFlow.first()
        assertFalse(restored.kidModeEnabled)
        assertNull(restored.kidModeUntilEpochMillis)
        SettingsRepositoryImpl(backgroundScope, store)
        store.kidModeDeadline.first { it == null }
    }

    @Test fun expirationPreservesOptionsAndManualProtection() = runTest {
        val store = store()
        store.setMasterProtectionEnabled(false)
        store.setKidModeEnabled(true)
        store.setKidModeTimer(15)
        val end = store.securityConfigFlow.first().kidModeUntilEpochMillis!!
        store.setKidModeOptions(false, true, false, true, false)
        store.expireKidMode(end - 1)
        assertEquals(end, store.securityConfigFlow.first().kidModeUntilEpochMillis)
        store.expireKidMode(end)
        val config = store.securityConfigFlow.first()
        assertFalse(config.kidModeEnabled)
        assertNull(config.kidModeUntilEpochMillis)
        assertTrue(config.isMasterProtectionEnabled)
        assertFalse(config.kidModeLockGames)
        assertFalse(config.kidModeBlockTikTok)
    }

    @Test fun replacingAndCancellingPreventStaleExpiration() = runTest {
        val store = store()
        store.setKidModeEnabled(true)
        store.setKidModeTimer(15)
        val old = store.kidModeDeadline.first()!!
        store.setKidModeTimer(60)
        store.expireKidMode(old)
        assertTrue(store.kidModeDeadline.first()!! > old)
        store.setKidModeTimer(null)
        store.expireKidMode(Long.MAX_VALUE)
        assertTrue(store.securityConfigFlow.first().kidModeEnabled)
        assertNull(store.kidModeDeadline.first())
    }

    @Test fun optionEditsRespectPauseAndStoppingClearsTimer() = runTest {
        val store = store()
        store.setKidModeEnabled(true)
        store.setKidModeTimer(30)
        store.setMasterProtectionEnabled(false)
        store.setKidModeOptions(true, false, true, false, true)
        assertFalse(store.securityConfigFlow.first().isMasterProtectionEnabled)
        store.setKidModeEnabled(false)
        store.setKidModeTimer(15)
        assertNull(store.kidModeDeadline.first())
        store.setKidModeEnabled(true)
        assertNull(store.securityConfigFlow.first().kidModeUntilEpochMillis)
    }
}
