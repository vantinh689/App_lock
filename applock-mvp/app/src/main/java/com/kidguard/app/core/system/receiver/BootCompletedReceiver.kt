package com.kidguard.app.core.system.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.kidguard.app.core.system.accessibility.LockEngineStateHolder
import com.kidguard.app.core.system.accessibility.UnlockSessionTracker
import com.kidguard.app.core.system.tamper.AntiTamperSessionManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Warms in-memory lock snapshots and clears any stale session tokens upon device boot or app upgrade.
 */
@AndroidEntryPoint
class BootCompletedReceiver : BroadcastReceiver() {

    @Inject
    lateinit var unlockSessionTracker: UnlockSessionTracker

    @Inject
    lateinit var lockEngineStateHolder: LockEngineStateHolder

    @Inject
    lateinit var antiTamperSessionManager: AntiTamperSessionManager

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            unlockSessionTracker.revokeAllSessions()
            antiTamperSessionManager.revokeAdminSession()
            // Accessing lockEngineStateHolder ensures Singleton pre-warms locked app cache early
            lockEngineStateHolder.getSecurityConfigSnapshot()
        }
    }
}
