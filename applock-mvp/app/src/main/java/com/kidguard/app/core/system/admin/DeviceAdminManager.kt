package com.kidguard.app.core.system.admin

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.kidguard.app.R
import com.kidguard.app.di.DeviceAdminComponent
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Helper managing the optional Anti-Uninstall Device Administrator state.
 */
@Singleton
class DeviceAdminManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val devicePolicyManager: DevicePolicyManager,
    @DeviceAdminComponent private val adminComponent: ComponentName
) {

    fun isDeviceAdminActive(): Boolean {
        return runCatching { devicePolicyManager.isAdminActive(adminComponent) }
            .getOrDefault(false)
    }

    fun buildEnableAdminIntent(): Intent {
        return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                context.getString(R.string.device_admin_description)
            )
        }
    }

    fun removeActiveAdminIfEnabled() {
        if (isDeviceAdminActive()) {
            runCatching { devicePolicyManager.removeActiveAdmin(adminComponent) }
        }
    }

    fun buildUninstallAppIntent(): Intent {
        return Intent(Intent.ACTION_DELETE).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
