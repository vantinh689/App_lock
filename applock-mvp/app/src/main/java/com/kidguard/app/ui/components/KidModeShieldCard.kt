package com.kidguard.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.MusicVideo
import androidx.compose.material.icons.outlined.OndemandVideo
import androidx.compose.material.icons.outlined.PublicOff
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.kidguard.app.domain.model.SecurityConfig
import com.kidguard.app.ui.theme.VaultCardShape
import com.kidguard.app.ui.theme.VaultDialogShape
import com.kidguard.app.ui.theme.VaultPillShape
import com.kidguard.app.ui.theme.VaultThemeExtras

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KidModeShieldCard(
    config: SecurityConfig,
    detectedGamesCount: Int,
    lockedAppLabels: List<String> = emptyList(),
    activeWebRules: List<String> = emptyList(),
    onSetTimer: (Int?) -> Unit,
    onToggleKidMode: (Boolean) -> Unit,
    onUpdateSubOptions: (
        blockTikTok: Boolean,
        blockHarmfulWeb: Boolean,
        blockShortVideos: Boolean,
        blockAppInstalls: Boolean,
        lockGames: Boolean
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = VaultThemeExtras.semanticColors
    val isActive = config.kidModeEnabled
    var choosingTimer by remember(isActive) { mutableStateOf(false) }
    if (choosingTimer) {
        AlertDialog(
            onDismissRequest = { choosingTimer = false },
            title = { Text("End Kid Mode automatically") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Only Kid Mode restrictions will end. Your saved app locks stay in place.")
                    for (minutes in listOf(15, 30, 60, 120)) {
                        TextButton(onClick = {
                            choosingTimer = false
                            onSetTimer(minutes)
                        }) { Text("In $minutes minutes") }
                    }
                    if (config.kidModeUntilEpochMillis != null) {
                        TextButton(onClick = {
                            choosingTimer = false
                            onSetTimer(null)
                        }) { Text("Keep Kid Mode on without a timer") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { choosingTimer = false }) { Text("Cancel") }
            }
        )
    }
    var showDetailsDialog by remember { mutableStateOf(false) }

    val borderColor = if (isActive) {
        semantic.protectedGreen.copy(alpha = 0.6f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    }
    val containerColor = if (isActive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    if (showDetailsDialog) {
        KidModeLockedSummaryDialog(
            config = config,
            lockedAppLabels = lockedAppLabels,
            activeWebRules = activeWebRules,
            onDismiss = { showDetailsDialog = false }
        )
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onToggleKidMode(!isActive) },
        shape = VaultCardShape,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.2.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(VaultCardShape)
                            .background(
                                if (isActive) semantic.protectedGreen.copy(alpha = 0.18f)
                                else MaterialTheme.colorScheme.primaryContainer
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ChildCare,
                            contentDescription = null,
                            tint = if (isActive) semantic.protectedGreen else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(25.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Kid Mode",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = VaultPillShape,
                                color = if (isActive) {
                                    semantic.protectedGreenContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                }
                            ) {
                                Text(
                                    text = if (isActive) "ON" else "OFF",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isActive) {
                                        semantic.onProtectedGreenContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = when {
                                !isActive -> "Temporarily restrict apps and websites without changing saved locks."
                                !config.isMasterProtectionEnabled -> "Protection is paused. Resume it on the dashboard."
                                lockedAppLabels.isEmpty() && activeWebRules.isEmpty() -> "No matching apps or web rules. Check the options below."
                                else -> "${lockedAppLabels.size} apps selected • ${activeWebRules.size} web rules"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Switch(
                    checked = isActive,
                    onCheckedChange = onToggleKidMode
                )
            }

            AnimatedVisibility(visible = isActive) {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    val endTime = config.kidModeUntilEpochMillis?.let {
                        android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(java.util.Date(it))
                    }
                    OutlinedButton(onClick = { choosingTimer = true }) {
                        Text(if (endTime == null) "Set Kid Mode timer" else "Ends at $endTime • Change timer")
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = config.kidModeBlockTikTok,
                            onClick = {
                                onUpdateSubOptions(
                                    !config.kidModeBlockTikTok,
                                    config.kidModeBlockHarmfulWeb,
                                    config.kidModeBlockShortVideos,
                                    config.kidModeBlockAppInstalls,
                                    config.kidModeLockGames
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.MusicVideo,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("Block TikTok") }
                        )

                        FilterChip(
                            selected = config.kidModeBlockHarmfulWeb,
                            onClick = {
                                onUpdateSubOptions(
                                    config.kidModeBlockTikTok,
                                    !config.kidModeBlockHarmfulWeb,
                                    config.kidModeBlockShortVideos,
                                    config.kidModeBlockAppInstalls,
                                    config.kidModeLockGames
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.PublicOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("Harmful Web Shield") }
                        )

                        FilterChip(
                            selected = config.kidModeBlockShortVideos,
                            onClick = {
                                onUpdateSubOptions(
                                    config.kidModeBlockTikTok,
                                    config.kidModeBlockHarmfulWeb,
                                    !config.kidModeBlockShortVideos,
                                    config.kidModeBlockAppInstalls,
                                    config.kidModeLockGames
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.OndemandVideo,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("Shorts & Reels Off") }
                        )

                        FilterChip(
                            selected = config.kidModeBlockAppInstalls,
                            onClick = {
                                onUpdateSubOptions(
                                    config.kidModeBlockTikTok,
                                    config.kidModeBlockHarmfulWeb,
                                    config.kidModeBlockShortVideos,
                                    !config.kidModeBlockAppInstalls,
                                    config.kidModeLockGames
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.InstallMobile,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("Block App/Game Installs") }
                        )

                        FilterChip(
                            selected = config.kidModeLockGames,
                            onClick = {
                                onUpdateSubOptions(
                                    config.kidModeBlockTikTok,
                                    config.kidModeBlockHarmfulWeb,
                                    config.kidModeBlockShortVideos,
                                    config.kidModeBlockAppInstalls,
                                    !config.kidModeLockGames
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.SportsEsports,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("Lock Games ($detectedGamesCount)") }
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { showDetailsDialog = true },
                        shape = VaultPillShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Review Kid Mode rules",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KidModeLockedSummaryDialog(
    config: SecurityConfig,
    lockedAppLabels: List<String>,
    activeWebRules: List<String>,
    onDismiss: () -> Unit
) {
    val semantic = VaultThemeExtras.semanticColors
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = VaultDialogShape,
        title = {
            Text(
                text = "Kid Mode rules",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Locked Apps & Installers
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Apps,
                        contentDescription = null,
                        tint = semantic.protectedGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Selected apps, stores and games (${lockedAppLabels.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (lockedAppLabels.isEmpty()) {
                    Text(
                        text = "No apps locked by Kid Mode options right now.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = lockedAppLabels.joinToString(separator = " • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                HorizontalDivider()

                // 2. Short-Form Video Shields
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.OndemandVideo,
                        contentDescription = null,
                        tint = semantic.protectedGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Short-Video Shields",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = if (config.kidModeBlockShortVideos) {
                        "• YouTube Shorts player & tab (in-app + youtube.com/shorts)\n• Facebook Reels viewer & tab (in-app + facebook.com/reel)\n• Kwai, Likee, SnackVideo and Instagram Reels links"
                    } else {
                        "Short-video shield is currently disabled in Kid Mode."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                HorizontalDivider()

                // 3. Blocked Web Links & Offline Keyword Filter
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.PublicOff,
                        contentDescription = null,
                        tint = semantic.protectedGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Web rules (${activeWebRules.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (config.kidModeBlockHarmfulWeb) {
                    Text(
                        text = "Offline URL Keyword & TLD Shield: .xxx, .porn, .sex, .adult, .bet, .casino + explicit, gambling & APK-mod URLs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.protectedGreen
                    )
                }

                Text(
                    text = activeWebRules.joinToString().ifEmpty { "No Kid Mode web rules selected." },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = VaultPillShape
            ) {
                Text("Got It")
            }
        }
    )
}
