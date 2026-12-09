package com.kidguard.app.core.system.oem

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class OemVendor(val displayName: String) {
    SAMSUNG("Samsung One UI"),
    XIAOMI("Xiaomi / HyperOS / MIUI"),
    OPPO("Oppo / Realme ColorOS"),
    VIVO("Vivo / iQOO OriginOS"),
    ONEPLUS("OnePlus OxygenOS"),
    HUAWEI("Huawei / Honor"),
    GENERIC("Standard Android")
}

data class OemBatteryHealthStatus(
    val vendor: OemVendor,
    val manufacturerName: String,
    val isBatteryOptimizationDisabled: Boolean,
    val requiresOemAutostartCheck: Boolean,
    val hasDirectOemSettingsScreen: Boolean,
    val checklistSteps: List<String>
) {
    val isFullyHealthy: Boolean
        get() = isBatteryOptimizationDisabled
}

/**
 * Detects aggressive OEM background killers (Samsung, Xiaomi, Oppo, Vivo, OnePlus)
 * and builds verified deep-link intents to Battery Optimization & Autostart screens.
 */
@Singleton
class OemBatteryHelper @Inject constructor(
    @ApplicationContext private val context: Context,
    private val powerManager: PowerManager,
    private val packageManager: PackageManager
) {

    fun isIgnoringBatteryOptimizations(): Boolean {
        return runCatching {
            powerManager.isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(false)
    }

    fun evaluateHealthStatus(): OemBatteryHealthStatus {
        val vendor = classifyManufacturer(Build.MANUFACTURER.orEmpty(), Build.BRAND.orEmpty())
        val isIgnoringDoze = isIgnoringBatteryOptimizations()
        val directOemIntent = resolveFirstAvailableComponentIntent(vendor)

        return OemBatteryHealthStatus(
            vendor = vendor,
            manufacturerName = Build.MANUFACTURER.orEmpty().ifBlank { "Android" },
            isBatteryOptimizationDisabled = isIgnoringDoze,
            requiresOemAutostartCheck = vendor != OemVendor.GENERIC,
            hasDirectOemSettingsScreen = directOemIntent != null,
            checklistSteps = guidanceStepsFor(vendor)
        )
    }

    @SuppressLint("BatteryLife")
    fun buildIgnoreBatteryOptimizationsIntent(): Intent {
        val directRequest = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (isIntentResolvable(directRequest)) {
            return directRequest
        }
        val listSettings = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (isIntentResolvable(listSettings)) listSettings else buildAppDetailsIntent()
    }

    /**
     * Resolves the manufacturer-specific Autostart / Background Limits settings activity,
     * falling back safely to App Info so `startActivity` never throws ActivityNotFoundException.
     */
    fun buildOemAutostartOrBackgroundIntent(): Intent {
        val vendor = classifyManufacturer(Build.MANUFACTURER.orEmpty(), Build.BRAND.orEmpty())
        return resolveFirstAvailableComponentIntent(vendor) ?: buildAppDetailsIntent()
    }

    fun buildAppDetailsIntent(): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun resolveFirstAvailableComponentIntent(vendor: OemVendor): Intent? {
        for ((pkg, cls) in candidateComponentsFor(vendor)) {
            val candidate = Intent().apply {
                component = ComponentName(pkg, cls)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (isIntentResolvable(candidate)) {
                return candidate
            }
        }
        return null
    }

    private fun isIntentResolvable(intent: Intent): Boolean {
        return runCatching {
            packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null
        }.getOrDefault(false)
    }

    companion object {
        fun classifyManufacturer(manufacturer: String, brand: String = ""): OemVendor {
            val combined = "${manufacturer.lowercase(Locale.ROOT)} ${brand.lowercase(Locale.ROOT)}"
            return when {
                "xiaomi" in combined || "redmi" in combined || "poco" in combined -> OemVendor.XIAOMI
                "samsung" in combined -> OemVendor.SAMSUNG
                "oneplus" in combined -> OemVendor.ONEPLUS
                "oppo" in combined || "realme" in combined -> OemVendor.OPPO
                "vivo" in combined || "iqoo" in combined -> OemVendor.VIVO
                "huawei" in combined || "honor" in combined -> OemVendor.HUAWEI
                else -> OemVendor.GENERIC
            }
        }

        fun guidanceStepsFor(vendor: OemVendor): List<String> = when (vendor) {
            OemVendor.SAMSUNG -> listOf(
                "Tap 'Disable Battery Optimization' (sets App Battery usage to Unrestricted).",
                "Open Device Care → Battery → Background usage limits → add VaultGuard to 'Never sleeping apps'."
            )

            OemVendor.XIAOMI -> listOf(
                "Enable 'Autostart' for VaultGuard in MIUI/HyperOS Security.",
                "Set Battery Saver for VaultGuard to 'No restrictions'.",
                "Optional: Lock VaultGuard in Recent Apps so 'Clear All' keeps protection active."
            )

            OemVendor.OPPO -> listOf(
                "Enable 'Auto-launch' and 'Allow background activity' in App Battery Management.",
                "Disable 'Optimize battery use' for VaultGuard."
            )

            OemVendor.VIVO -> listOf(
                "Enable 'Autostart' in Vivo Permission Manager.",
                "Allow 'High background power consumption' so OriginOS/FuntouchOS never pauses locking."
            )

            OemVendor.ONEPLUS -> listOf(
                "Set Battery Optimization to 'Don't optimize' (Allow background activity).",
                "Enable 'Auto-launch' for VaultGuard."
            )

            OemVendor.HUAWEI -> listOf(
                "Open App Launch → turn off 'Manage automatically' for VaultGuard.",
                "Enable Auto-launch, Secondary launch, and Run in background."
            )

            OemVendor.GENERIC -> listOf(
                "Set VaultGuard battery usage to 'Unrestricted' so Android Doze never delays locking."
            )
        }

        private fun candidateComponentsFor(vendor: OemVendor): List<Pair<String, String>> = when (vendor) {
            OemVendor.XIAOMI -> listOf(
                "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
                "com.miui.powerkeeper" to "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"
            )

            OemVendor.SAMSUNG -> listOf(
                "com.samsung.android.lool" to "com.samsung.android.sm.battery.ui.BatteryActivity",
                "com.samsung.android.lool" to "com.samsung.android.sm.ui.battery.BatteryActivity",
                "com.samsung.android.sm" to "com.samsung.android.sm.ui.battery.BatteryActivity"
            )

            OemVendor.OPPO -> listOf(
                "com.oplus.safecenter" to "com.oplus.safecenter.startupapp.StartupAppListActivity",
                "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
                "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity"
            )

            OemVendor.VIVO -> listOf(
                "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
                "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"
            )

            OemVendor.ONEPLUS -> listOf(
                "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
                "com.oplus.safecenter" to "com.oplus.safecenter.startupapp.StartupAppListActivity"
            )

            OemVendor.HUAWEI -> listOf(
                "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity"
            )

            OemVendor.GENERIC -> emptyList()
        }
    }
}
