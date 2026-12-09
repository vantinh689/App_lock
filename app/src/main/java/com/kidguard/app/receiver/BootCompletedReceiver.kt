package com.kidguard.app.receiver

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.kidguard.app.MainActivity
import com.kidguard.app.R
import com.kidguard.app.data.GuardPrefs
import com.kidguard.app.service.GuardAccessibilityService

class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager
        val isUserUnlocked = userManager?.isUserUnlocked ?: true

        // Direct Boot safety: NEVER touch Credential-Encrypted SharedPreferences before first unlock
        if (!isUserUnlocked) {
            isAccessibilityServiceEnabledInSettings(context)
            return
        }

        val prefs = GuardPrefs(context)
        if (!prefs.isProtectionEnabled || !prefs.hasPin()) {
            cancelBootAlertNotification(context)
            return
        }

        val enabledInSettings = isAccessibilityServiceEnabledInSettings(context)
        if (enabledInSettings && GuardAccessibilityService.isRunning) {
            cancelBootAlertNotification(context)
            return
        }

        if (!enabledInSettings || !GuardAccessibilityService.isRunning) {
            postRestartProtectionAlert(context)
        }
    }

    private fun postRestartProtectionAlert(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val channel = NotificationChannel(
            ALERT_CHANNEL_ID,
            context.getString(R.string.boot_alert_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.boot_alert_channel_description)
        }
        nm.createNotificationChannel(channel)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            BOOT_ALERT_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val message = context.getString(R.string.boot_alert_message)
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle(context.getString(R.string.boot_alert_title))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        nm.notify(BOOT_ALERT_NOTIFICATION_ID, notification)
    }

    companion object {
        const val ALERT_CHANNEL_ID = "kidguard_protection_alerts"
        const val BOOT_ALERT_NOTIFICATION_ID = 9101

        fun isAccessibilityServiceEnabledInSettings(context: Context): Boolean {
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            if (enabledServices.isBlank()) return false

            val component = ComponentName(context, GuardAccessibilityService::class.java)
            val full = component.flattenToString()
            val short = component.flattenToShortString()
            return enabledServices.split(':').any { entry ->
                entry.equals(full, ignoreCase = true) || entry.equals(short, ignoreCase = true)
            }
        }

        fun cancelBootAlertNotification(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(BOOT_ALERT_NOTIFICATION_ID)
        }
    }
}
