package com.kidguard.app.ui.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kidguard.app.domain.model.AppCategory
import com.kidguard.app.ui.components.KidModeShieldCard
import com.kidguard.app.ui.components.OfflinePrivacyBadge
import com.kidguard.app.ui.components.ProtectionStatusCard
import com.kidguard.app.ui.onboarding.GooglePlayAccessibilityDisclosureDialog
import com.kidguard.app.ui.theme.VaultCardShape
import com.kidguard.app.ui.theme.VaultPillShape
import com.kidguard.app.ui.theme.VaultThemeExtras

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onPrepareExternalNavigation: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshHealthState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (state.showAccessibilityDisclosureModal) {
        GooglePlayAccessibilityDisclosureDialog(
            onAccept = {
                viewModel.acceptDisclosureAndOpenSettings { intent ->
                    onPrepareExternalNavigation()
                    runCatching { context.startActivity(intent) }
                }
            },
            onDecline = viewModel::dismissDisclosureModal
        )
    }

    val handleBannerFix: () -> Unit = {
        when (state.healthIssue) {
            HealthIssueType.MASTER_PAUSED -> viewModel.resumeMasterProtection()
            HealthIssueType.MISSING_OVERLAY -> {
                onPrepareExternalNavigation()
                runCatching { context.startActivity(viewModel.buildOverlayIntent()) }
            }
            HealthIssueType.SERVICE_DISCONNECTED, HealthIssueType.MISSING_ACCESSIBILITY -> {
                viewModel.onFixAccessibilityClicked { intent ->
                    onPrepareExternalNavigation()
                    runCatching { context.startActivity(intent) }
                }
            }
            HealthIssueType.OEM_BATTERY_OPTIMIZED -> {
                onPrepareExternalNavigation()
                runCatching { context.startActivity(viewModel.buildBatteryGuardIntent()) }
            }
            HealthIssueType.NONE -> Unit
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "VaultGuard",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            OfflinePrivacyBadge(text = "100% Offline")
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (state.isLoadingApps) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "status_banner") {
                    ProtectionStatusCard(
                        isHealthy = state.healthIssue == HealthIssueType.NONE,
                        headline = state.statusHeadline,
                        subtitle = state.statusSubtitle,
                        actionLabel = state.statusActionLabel,
                        onActionClick = handleBannerFix
                    )
                }

                item(key = "kid_mode_card") {
                    KidModeShieldCard(
                        config = state.securityConfig,
                        detectedGamesCount = state.detectedGamesCount,
                        lockedAppLabels = state.kidModeLockedAppLabels,
                        activeWebRules = state.kidModeWebRules,
                        onToggleKidMode = viewModel::setKidModeEnabled,
                        onUpdateSubOptions = viewModel::updateKidModeSubOptions
                    )
                }

                item(key = "search_and_filters") {
                    Column {
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = viewModel::onSearchQueryChanged,
                            placeholder = { Text("Search installed apps...") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = null
                                )
                            },
                            trailingIcon = {
                                if (state.searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                                        Icon(
                                            imageVector = Icons.Outlined.Clear,
                                            contentDescription = "Clear search"
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            shape = VaultPillShape,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            DashboardFilter.entries.forEach { filter ->
                                FilterChip(
                                    selected = state.selectedFilter == filter,
                                    onClick = { viewModel.onFilterSelected(filter) },
                                    label = {
                                        val labelText = if (filter == DashboardFilter.LOCKED) {
                                            "Locked (${state.lockedCount})"
                                        } else {
                                            filter.label
                                        }
                                        Text(labelText)
                                    }
                                )
                            }
                        }
                    }
                }

                if (state.suggestedItems.isEmpty() && state.otherItems.isEmpty()) {
                    item(key = "empty_results") {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            val message = when {
                                state.searchQuery.isNotBlank() -> "No apps match this search."
                                state.selectedFilter == DashboardFilter.LOCKED -> "No apps selected. Choose an app to lock."
                                state.selectedFilter == DashboardFilter.ALL -> "No installed apps found."
                                else -> "No apps in this category."
                            }
                            Text(message, style = MaterialTheme.typography.bodyMedium)
                            if (state.selectedFilter != DashboardFilter.ALL || state.searchQuery.isNotEmpty()) {
                                TextButton(onClick = viewModel::resetAppFilters) { Text("Show all apps") }
                            }
                        }
                    }
                }

                if (state.suggestedItems.isNotEmpty()) {
                    item(key = "header_suggested") {
                        SectionTitle(
                            title = "Suggested Sensitive & Anti-Bypass Apps",
                            subtitle = "Banking, Messaging, Gallery, Settings & Play Store"
                        )
                    }
                    items(
                        items = state.suggestedItems,
                        key = { "sug_${it.packageName}" }
                    ) { app ->
                        AppLockRowCard(
                            item = app,
                            cachedIcon = viewModel.getCachedIcon(app.packageName),
                            loadIcon = { viewModel.loadIcon(app.packageName) },
                            onTimedLock = { minutes -> viewModel.toggleAppLock(app, true, minutes) },
                            onToggleLock = { locked -> viewModel.toggleAppLock(app, locked) },
                            onToggleFakeCrash = { stealth -> viewModel.toggleFakeCrash(app, stealth) }
                        )
                    }
                }

                if (state.otherItems.isNotEmpty()) {
                    item(key = "header_all_apps") {
                        SectionTitle(
                            title = if (state.suggestedItems.isNotEmpty()) "Other installed apps" else "Matching apps",
                            subtitle = "${state.otherItems.size} apps"
                        )
                    }
                    items(
                        items = state.otherItems,
                        key = { "app_${it.packageName}" }
                    ) { app ->
                        AppLockRowCard(
                            item = app,
                            cachedIcon = viewModel.getCachedIcon(app.packageName),
                            loadIcon = { viewModel.loadIcon(app.packageName) },
                            onTimedLock = { minutes -> viewModel.toggleAppLock(app, true, minutes) },
                            onToggleLock = { locked -> viewModel.toggleAppLock(app, locked) },
                            onToggleFakeCrash = { stealth -> viewModel.toggleFakeCrash(app, stealth) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(
    title: String,
    subtitle: String
) {
    Column(modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AppLockRowCard(
    item: DashboardAppItem,
    cachedIcon: ImageBitmap?,
    loadIcon: suspend () -> ImageBitmap?,
    onTimedLock: (Int?) -> Unit,
    onToggleLock: (Boolean) -> Unit,
    onToggleFakeCrash: (Boolean) -> Unit
) {
    val semantic = VaultThemeExtras.semanticColors
    var choosingDuration by remember(item.packageName) { mutableStateOf(false) }
    if (choosingDuration && !item.lockedByKidMode) {
        AlertDialog(
            onDismissRequest = { choosingDuration = false },
            title = { Text("Lock ${item.appLabel}") },
            text = {
                Column {
                    Text("Lock now and unlock automatically when the timer ends.")
                    if (item.manuallyLocked) {
                        Text("Choosing a duration replaces the current lock.")
                    }
                    listOf(5, 15, 30, 60).forEach { minutes ->
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                choosingDuration = false
                                onTimedLock(minutes)
                            }
                        ) { Text("$minutes minutes") }
                    }
                    if (item.lockUntilEpochMillis != null) {
                        TextButton(onClick = {
                            choosingDuration = false
                            onTimedLock(null)
                        }) { Text("Keep locked without a timer") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { choosingDuration = false }) { Text("Cancel") }
            }
        )
    }
    var iconBitmap by remember(item.packageName) { mutableStateOf(cachedIcon) }

    LaunchedEffect(item.packageName) {
        if (iconBitmap == null) {
            iconBitmap = loadIcon()
        }
    }

    Card(
        shape = VaultCardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (item.isLocked) {
                semantic.protectedGreen.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.32f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !item.lockedByKidMode) { onToggleLock(!item.isLocked) }
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                val bmp = iconBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = item.appLabel,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(VaultCardShape)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(VaultCardShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Android,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = item.appLabel,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (item.isLocked) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = "Locked",
                                tint = semantic.protectedGreen,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        if (item.lockedByKidMode) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = VaultPillShape,
                                color = semantic.protectedGreenContainer
                            ) {
                                Text(
                                    text = "KID MODE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = semantic.onProtectedGreenContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = categorySubtitle(item),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.isCriticalAntiBypass) {
                            semantic.protectedGreen
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = if (item.lockedByKidMode) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!item.lockedByKidMode) {
                    IconButton(onClick = { choosingDuration = true }) {
                        Icon(
                            Icons.Outlined.Timer,
                            contentDescription = "Set lock timer for ${item.appLabel}",
                            tint = if (item.lockUntilEpochMillis != null) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = item.isLocked,
                    enabled = !item.lockedByKidMode,
                    onCheckedChange = onToggleLock
                )
            }

            item.lockUntilEpochMillis?.let { end ->
                val time = android.text.format.DateFormat.getTimeFormat(LocalContext.current)
                    .format(java.util.Date(end))
                Text(
                    if (item.lockedByKidMode) "Timer ends at $time • Kid Mode stays on"
                    else "Locked until $time",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Per-app Stealth Fake Crash Cover toggle when locked
            if (item.isLocked && !item.lockedByKidMode) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = VaultPillShape,
                    color = if (item.fakeCrashEnabled) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                    },
                    modifier = Modifier
                        .clip(VaultPillShape)
                        .clickable { onToggleFakeCrash(!item.fakeCrashEnabled) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BugReport,
                            contentDescription = null,
                            tint = if (item.fakeCrashEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (item.fakeCrashEnabled) {
                                "Stealth Fake Crash ON (Hold 'Close app' 2s to unlock)"
                            } else {
                                "Enable Stealth Fake Crash Cover"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (item.fakeCrashEnabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun categorySubtitle(item: DashboardAppItem): String {
    if (item.lockedByKidMode) {
        return if (item.manuallyLocked) "Stays locked after Kid Mode" else "Locked only during Kid Mode"
    }
    if (item.isCriticalAntiBypass) return "Anti-Bypass System Protection"
    return when (item.category) {
        AppCategory.SYSTEM_CRITICAL -> "System Protection"
        AppCategory.FINANCE -> "Banking & Finance"
        AppCategory.SOCIAL_MESSAGING -> "Messaging & Social"
        AppCategory.MEDIA_GALLERY -> "Gallery & Personal Files"
        AppCategory.GAMES -> "Game"
        AppCategory.SUGGESTED_SENSITIVE -> "Sensitive App"
        AppCategory.OTHER -> item.packageName
    }
}
