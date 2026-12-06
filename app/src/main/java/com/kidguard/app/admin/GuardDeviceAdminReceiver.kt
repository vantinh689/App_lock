package com.kidguard.app.admin

import android.app.admin.DeviceAdminReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.kidguard.app.data.GuardPrefs

class GuardDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        GuardPrefs(context).appendBlockLog("Đã bật quyền chống gỡ cài đặt (Device Admin)")
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        GuardPrefs(context).appendBlockLog("Cảnh báo: Có yêu cầu tắt quyền chống gỡ KidGuard")
        return "Tắt quyền này sẽ cho phép gỡ cài đặt KidGuard. Chỉ phụ huynh mới nên thực hiện thao tác này."
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        GuardPrefs(context).appendBlockLog("Đã tắt quyền chống gỡ cài đặt (Device Admin)")
    }

    companion object {
        fun componentName(context: Context): ComponentName {
            return ComponentName(context.applicationContext, GuardDeviceAdminReceiver::class.java)
        }
    }
}
