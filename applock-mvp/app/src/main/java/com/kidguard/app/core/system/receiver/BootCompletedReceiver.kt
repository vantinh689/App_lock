package com.kidguard.app.core.system.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import com.kidguard.app.core.system.accessibility.LockEngineStateHolder
import com.kidguard.app.core.system.accessibility.UnlockSessionTracker
import com.kidguard.app.core.system.tamper.AntiTamperSessionManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/** Defers credential-protected storage initialization until the user has unlocked. */
class BootCompletedReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface BootDependencies {
        fun unlockSessionTracker(): UnlockSessionTracker
        fun lockEngineStateHolder(): LockEngineStateHolder
        fun antiTamperSessionManager(): AntiTamperSessionManager
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return
        // Resolve the Hilt graph only after this check. Field injection happens too early.
        if (!context.getSystemService(UserManager::class.java).isUserUnlocked) return
        val dependencies = EntryPointAccessors.fromApplication(
            context.applicationContext, BootDependencies::class.java
        )
        dependencies.unlockSessionTracker().revokeAllSessions()
        dependencies.antiTamperSessionManager().revokeAdminSession()
        dependencies.lockEngineStateHolder().getSecurityConfigSnapshot()
    }

    private companion object {
        val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED
        )
    }
}
