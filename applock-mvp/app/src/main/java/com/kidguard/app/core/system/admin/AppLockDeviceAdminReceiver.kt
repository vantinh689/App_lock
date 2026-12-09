package com.kidguard.app.core.system.admin

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.kidguard.app.R
import com.kidguard.app.di.ApplicationScope
import com.kidguard.app.domain.repository.SettingsRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Synchronizes Android Device Administrator status with DataStore preferences
 * to protect VaultGuard from unauthorized uninstallation or force-stop attempts.
 */
class AppLockDeviceAdminReceiver : DeviceAdminReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface DeviceAdminEntryPoint {
        fun settingsRepository(): SettingsRepository
        @ApplicationScope
        fun applicationScope(): CoroutineScope
    }

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        updateSetting(context, enabled = true)
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return context.getString(R.string.device_admin_description)
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        updateSetting(context, enabled = false)
    }

    private fun updateSetting(context: Context, enabled: Boolean) {
        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            DeviceAdminEntryPoint::class.java
        )
        entryPoint.applicationScope().launch {
            entryPoint.settingsRepository().setAntiUninstallEnabled(enabled)
        }
    }
}
