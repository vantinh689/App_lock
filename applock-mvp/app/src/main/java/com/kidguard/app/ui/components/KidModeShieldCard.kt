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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.OndemandVideo
import androidx.compose.material.icons.outlined.PublicOff
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.kidguard.app.domain.model.SecurityConfig
import com.kidguard.app.ui.theme.VaultCardShape
import com.kidguard.app.ui.theme.VaultPillShape
import com.kidguard.app.ui.theme.VaultThemeExtras

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KidModeShieldCard(
    config: SecurityConfig,
    detectedGamesCount: Int,
    onToggleKidMode: (Boolean) -> Unit,
    onUpdateSubOptions: (
        blockHarmfulWeb: Boolean,
        blockShortVideos: Boolean,
        blockAppInstalls: Boolean,
        lockGames: Boolean
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = VaultThemeExtras.semanticColors
    val isActive = config.kidModeEnabled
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
                                    text = if (isActive) "ACTIVE" else "1-TAP SAFE",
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
                            text = if (isActive) {
                                "Blocking harmful links, Shorts/Reels, game installs & $detectedGamesCount games"
                            } else {
                                "Instantly lock harmful websites, Shorts/Reels, Play Store & games"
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
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = config.kidModeBlockHarmfulWeb,
                            onClick = {
                                onUpdateSubOptions(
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
                }
            }
        }
    }
}
