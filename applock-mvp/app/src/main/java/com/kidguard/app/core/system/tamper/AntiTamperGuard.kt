package com.kidguard.app.core.system.tamper

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.kidguard.app.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight, bounded Accessibility node snapshot used for fast tamper evaluation
 * and deterministic JVM unit testing.
 */
data class WindowInspectionSnapshot(
    val packageName: String,
    val eventClassName: String?,
    val collectedTexts: List<String>,
    val collectedViewIds: List<String>
)

/**
 * Layer 2 Anti-Tamper Guard:
 * Monitors `com.android.settings` and Android Package Installers on `TYPE_WINDOW_STATE_CHANGED`
 * and `TYPE_WINDOW_CONTENT_CHANGED` to block unauthorized Force Stop, Clear Data, Device Admin
 * deactivation, Accessibility Service disabling, and Uninstallation of VaultGuard.
 *
 * Performance & Memory Guarantees:
 * - Immediate O(1) exit for all non-settings/non-installer packages.
 * - Content-change debounce (160ms) inside Settings to prevent scroll jank or battery drain.
 * - Strict depth limit ([MAX_TRAVERSAL_DEPTH] = 6) and node cap ([MAX_VISITED_NODES] = 64).
 * - Deterministic `AccessibilityNodeInfo.recycle()` on API < 33 (`TIRAMISU`).
 */
@Singleton
class AntiTamperGuard @Inject constructor(
    @ApplicationContext private val context: Context
) {
    @Volatile
    private var lastContentScanElapsedMs: Long = 0L

    private val ownPackageName: String by lazy { context.packageName.lowercase(Locale.ROOT) }
    private val appNameLower: String by lazy {
        context.getString(R.string.app_name).lowercase(Locale.ROOT)
    }
    private val serviceLabelLower: String by lazy {
        context.getString(R.string.accessibility_service_label).lowercase(Locale.ROOT)
    }
    private val adminLabelLower: String by lazy {
        context.getString(R.string.device_admin_label).lowercase(Locale.ROOT)
    }

    fun isMonitoredPackage(packageName: String): Boolean {
        return packageName in MONITORED_PACKAGES
    }

    /**
     * Inspects the active window if [packageName] is a monitored Settings/PackageInstaller package.
     * Returns `true` if an unauthorized tamper surface targeting VaultGuard is currently displayed.
     */
    fun shouldBlockTamperAttempt(
        packageName: String,
        eventType: Int,
        eventClassName: String?,
        rootNodeProvider: () -> AccessibilityNodeInfo?
    ): Boolean {
        if (packageName !in MONITORED_PACKAGES) return false

        val nowElapsed = SystemClock.elapsedRealtime()
        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (nowElapsed - lastContentScanElapsedMs < CONTENT_EVENT_DEBOUNCE_MS) {
                return false
            }
            lastContentScanElapsedMs = nowElapsed
        } else if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            lastContentScanElapsedMs = nowElapsed
        } else {
            return false
        }

        val rootNode = rootNodeProvider() ?: return false
        val snapshot = try {
            collectBoundedSnapshot(
                packageName = packageName,
                eventClassName = eventClassName,
                root = rootNode
            )
        } finally {
            recycleIfLegacyApi(rootNode)
        }

        return evaluateSnapshot(
            snapshot = snapshot,
            ownPackageLower = ownPackageName,
            appNameLower = appNameLower,
            serviceLabelLower = serviceLabelLower,
            adminLabelLower = adminLabelLower
        )
    }

    private fun collectBoundedSnapshot(
        packageName: String,
        eventClassName: String?,
        root: AccessibilityNodeInfo
    ): WindowInspectionSnapshot {
        val texts = ArrayList<String>(32)
        val viewIds = ArrayList<String>(24)

        // Pair of (node, depth). Note: `root` is recycled by caller; children are recycled here.
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>(32)
        queue.addLast(root to 0)
        var visited = 0

        while (queue.isNotEmpty() && visited < MAX_VISITED_NODES) {
            val (current, depth) = queue.removeFirst()
            visited++

            try {
                current.text?.toString()?.takeIf { it.isNotBlank() }?.let {
                    texts.add(it.lowercase(Locale.ROOT))
                }
                current.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let {
                    texts.add(it.lowercase(Locale.ROOT))
                }
                current.viewIdResourceName?.takeIf { it.isNotBlank() }?.let {
                    viewIds.add(it.lowercase(Locale.ROOT))
                }

                if (depth < MAX_TRAVERSAL_DEPTH) {
                    val childCount = current.childCount.coerceAtMost(MAX_CHILDREN_PER_NODE)
                    for (i in 0 until childCount) {
                        if (visited + queue.size >= MAX_VISITED_NODES) break
                        val child = current.getChild(i) ?: continue
                        queue.addLast(child to (depth + 1))
                    }
                }
            } finally {
                if (current !== root) {
                    recycleIfLegacyApi(current)
                }
            }
        }

        // Recycle any remaining queued child nodes if MAX_VISITED_NODES was reached early
        while (queue.isNotEmpty()) {
            val (remaining, _) = queue.removeFirst()
            if (remaining !== root) {
                recycleIfLegacyApi(remaining)
            }
        }

        return WindowInspectionSnapshot(
            packageName = packageName,
            eventClassName = eventClassName,
            collectedTexts = texts,
            collectedViewIds = viewIds
        )
    }

    private fun recycleIfLegacyApi(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            runCatching { node.recycle() }
        }
    }

    companion object {
        private const val MAX_TRAVERSAL_DEPTH = 6
        private const val MAX_VISITED_NODES = 64
        private const val MAX_CHILDREN_PER_NODE = 16
        private const val CONTENT_EVENT_DEBOUNCE_MS = 160L

        private const val SHORT_BRAND_TOKEN = "vaultguard"

        val MONITORED_PACKAGES = setOf(
            "com.android.settings",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller"
        )

        private val PACKAGE_INSTALLERS = setOf(
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller"
        )

        private val APP_INFO_AND_STORAGE_ACTION_TOKENS = listOf(
            "force stop",
            "buộc dừng",
            "uninstall",
            "gỡ cài đặt",
            "clear data",
            "xóa dữ liệu",
            "clear storage",
            "xóa bộ nhớ",
            "manage space",
            "manage storage",
            "quản lý dung lượng",
            "deactivate",
            "hủy kích hoạt",
            "remove active admin",
            "turn off",
            "disable"
        )

        private val TAMPER_VIEW_ID_TOKENS = listOf(
            "entity_header_title",
            "admin_name",
            "admin_warning",
            "action_button",
            "force_stop",
            "uninstall_button"
        )

        private val DETAIL_SCREEN_CLASS_TOKENS = listOf(
            "installedappdetails",
            "appstoragesettings",
            "deviceadminadd",
            "toggleaccessibilityservice"
        )

        /**
         * Pure evaluation function testable in JVM unit tests without Android framework mocks.
         */
        fun evaluateSnapshot(
            snapshot: WindowInspectionSnapshot,
            ownPackageLower: String,
            appNameLower: String,
            serviceLabelLower: String,
            adminLabelLower: String
        ): Boolean {
            if (snapshot.packageName !in MONITORED_PACKAGES) return false

            val mentionsOurApp = snapshot.collectedTexts.any { text ->
                text.contains(SHORT_BRAND_TOKEN) ||
                    text.contains(appNameLower) ||
                    text.contains(serviceLabelLower) ||
                    text.contains(adminLabelLower) ||
                    text.contains(ownPackageLower)
            }
            if (!mentionsOurApp) return false

            // 1. Any Package Installer dialog mentioning our app/package -> Uninstall attempt!
            if (snapshot.packageName in PACKAGE_INSTALLERS) {
                return true
            }

            // 2. Known system detail activity class (App Info, Storage, DeviceAdminAdd, Accessibility Toggle)
            val clsLower = snapshot.eventClassName?.lowercase(Locale.ROOT).orEmpty()
            if (DETAIL_SCREEN_CLASS_TOKENS.any { token -> clsLower.contains(token) }) {
                return true
            }

            // 3. Accessibility Service Detail screen (contains our unique service description or service label + switch/off)
            val mentionsOurUniqueDisclosure = snapshot.collectedTexts.any { text ->
                text.contains("used exclusively to detect") ||
                    text.contains("prevents unauthorized users from uninstalling")
            }
            if (mentionsOurUniqueDisclosure) {
                return true
            }

            // 4. App Info / Device Admin / Storage screen in com.android.settings:
            // Must exhibit BOTH our app identity AND an actionable tamper control or header ID
            // (so simply seeing "VaultGuard" as one row in a long Apps list does not false-trigger,
            // EXCEPT when VaultGuard's actual detail page with Force Stop / Uninstall / Storage / Deactivate is open).
            val hasTamperControlText = snapshot.collectedTexts.any { text ->
                APP_INFO_AND_STORAGE_ACTION_TOKENS.any { action -> text.contains(action) }
            }
            val hasDetailHeaderId = snapshot.collectedViewIds.any { id ->
                TAMPER_VIEW_ID_TOKENS.any { token -> id.contains(token) }
            }

            return hasTamperControlText || hasDetailHeaderId
        }
    }
}
