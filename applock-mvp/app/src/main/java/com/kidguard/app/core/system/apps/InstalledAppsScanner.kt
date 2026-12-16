package com.kidguard.app.core.system.apps

import android.content.BroadcastReceiver
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.kidguard.app.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.kidguard.app.core.system.SystemProtectionPackages
import com.kidguard.app.di.IoDispatcher
import com.kidguard.app.domain.model.AppCategory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class InstalledAppInfo(
    val packageName: String,
    val appLabel: String,
    val category: AppCategory,
    val isAutoSuggestedCritical: Boolean
) {
    val isSuggestedSensitive: Boolean
        get() = isAutoSuggestedCritical ||
            category == AppCategory.FINANCE ||
            category == AppCategory.SOCIAL_MESSAGING ||
            category == AppCategory.MEDIA_GALLERY
}

@Singleton
class InstalledAppsScanner @Inject constructor(
    @ApplicationScope appScope: CoroutineScope,
    @ApplicationContext private val context: Context,
    private val packageManager: PackageManager,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    // Bound concurrent package lookups and bitmap allocations during a fling.
    private val iconDispatcher = ioDispatcher.limitedParallelism(2)
    private val iconCache = LruCache<String, ImageBitmap>(140)
    private val scanMutex = Mutex()

    private val inventory = MutableStateFlow<Map<String, InstalledAppInfo>?>(null)
    val installedApps = inventory.filterNotNull()

    fun snapshot(packageName: String): InstalledAppInfo? = inventory.value?.get(packageName)

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        // This singleton and its receiver share the application lifetime.
        ContextCompat.registerReceiver(context, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_PACKAGE_REMOVED &&
                    intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
                appScope.launch { getInstalledApps(forceRefresh = true) }
            }
        }, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        appScope.launch { getInstalledApps() }
    }

    suspend fun getInstalledApps(forceRefresh: Boolean = false): List<InstalledAppInfo> =
        withContext(ioDispatcher) {
            if (!forceRefresh) {
                inventory.value?.values?.toList()?.let { return@withContext it }
            }
            scanMutex.withLock {
                if (!forceRefresh) {
                    inventory.value?.values?.toList()?.let { return@withLock it }
                }

                val selfPkg = context.packageName
                val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }

                val discoveredPackages = linkedSetOf<String>()
                runCatching {
                    packageManager.queryIntentActivities(launcherIntent, 0)
                        .forEach { resolveInfo ->
                            val pkg = resolveInfo.activityInfo?.packageName
                            if (!pkg.isNullOrBlank() && pkg != selfPkg) {
                                discoveredPackages.add(pkg)
                            }
                        }
                }

                // Always include critical anti-bypass, App Store & short-video packages if present on device
                val criticalAndStorePackages = SystemProtectionPackages.AUTO_SUGGEST_CRITICAL +
                    SystemProtectionPackages.APP_STORES_AND_SIDELOADERS +
                    SystemProtectionPackages.TIKTOK_PACKAGES + SystemProtectionPackages.SHORT_VIDEO_APPS
                for (criticalPkg in criticalAndStorePackages) {
                    if (criticalPkg != selfPkg && isPackageInstalled(criticalPkg)) {
                        discoveredPackages.add(criticalPkg)
                    }
                }

                val result = discoveredPackages.mapNotNull { pkg ->
                    val appInfo = runCatching {
                        packageManager.getApplicationInfo(pkg, 0)
                    }.getOrNull() ?: return@mapNotNull null

                    val label = runCatching {
                        packageManager.getApplicationLabel(appInfo).toString()
                    }.getOrDefault(pkg).ifBlank { pkg }

                    val isCritical = pkg in SystemProtectionPackages.AUTO_SUGGEST_CRITICAL ||
                        pkg in SystemProtectionPackages.APP_STORES_AND_SIDELOADERS
                    val category = classifyPackage(appInfo, pkg, label, isCritical)

                    InstalledAppInfo(
                        packageName = pkg,
                        appLabel = label,
                        category = category,
                        isAutoSuggestedCritical = isCritical
                    )
                }.sortedWith(
                    compareByDescending<InstalledAppInfo> { it.isAutoSuggestedCritical }
                        .thenBy { categorySortPriority(it.category) }
                        .thenBy { it.appLabel.lowercase(Locale.ROOT) }
                )

                inventory.value = result.associateBy { it.packageName }
                result
            }
        }

    suspend fun loadAppIconBitmap(packageName: String): ImageBitmap? {
        iconCache.get(packageName)?.let { return it }
        return withContext(iconDispatcher) {
            iconCache.get(packageName) ?: runCatching {
                val drawable = packageManager.getApplicationIcon(packageName)
                drawable.toBitmap(width = 96, height = 96).asImageBitmap().also { bmp ->
                    bmp.prepareToDraw()
                    iconCache.put(packageName, bmp)
                }
            }.getOrNull()
        }
    }

    fun getCachedIcon(packageName: String): ImageBitmap? = iconCache.get(packageName)

    private fun isPackageInstalled(packageName: String): Boolean {
        return runCatching {
            packageManager.getApplicationInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }

    private fun categorySortPriority(category: AppCategory): Int = when (category) {
        AppCategory.SYSTEM_CRITICAL -> 0
        AppCategory.FINANCE -> 1
        AppCategory.SOCIAL_MESSAGING -> 2
        AppCategory.MEDIA_GALLERY -> 3
        AppCategory.GAMES -> 4
        AppCategory.SUGGESTED_SENSITIVE -> 5
        AppCategory.OTHER -> 6
    }

    @Suppress("DEPRECATION")
    private fun classifyPackage(
        appInfo: ApplicationInfo,
        packageName: String,
        label: String,
        isCritical: Boolean
    ): AppCategory {
        if (isCritical) return AppCategory.SYSTEM_CRITICAL
        if (
            appInfo.category == ApplicationInfo.CATEGORY_GAME ||
            (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
        ) {
            return AppCategory.GAMES
        }
        val probe = "${packageName.lowercase(Locale.ROOT)} ${label.lowercase(Locale.ROOT)}"
        return when {
            GAME_KEYWORDS.any { it in probe } -> AppCategory.GAMES
            FINANCE_KEYWORDS.any { it in probe } -> AppCategory.FINANCE
            SOCIAL_KEYWORDS.any { it in probe } -> AppCategory.SOCIAL_MESSAGING
            MEDIA_KEYWORDS.any { it in probe } -> AppCategory.MEDIA_GALLERY
            else -> AppCategory.OTHER
        }
    }

    companion object {
        private val FINANCE_KEYWORDS = listOf(
            "bank", "wallet", "paypal", "pay", "finance", "crypto",
            "binance", "coinbase", "revolut", "momo", "zalopay", "vcb", "mbbank", "techcombank"
        )

        private val SOCIAL_KEYWORDS = listOf(
            "whatsapp", "telegram", "messenger", "facebook", "instagram",
            "signal", "discord", "zalo", "viber", "wechat", "snapchat",
            "tiktok", "twitter", "threads", "messages", "messaging", "mms", "gmail", "email"
        )

        private val MEDIA_KEYWORDS = listOf(
            "gallery", "photos", "photo", "camera", "myfiles",
            "documentsui", "files", "album", "video"
        )

        private val GAME_KEYWORDS = listOf(
            "roblox", "minecraft", "pubg", "freefire", "garena", "supercell",
            "brawlstars", "clash", "genshin", "mobilelegends", "subway", "amongus",
            "candycrush", "gameloft", "rovio", "miniclip", "mojang", "ea.game"
        )
    }
}
