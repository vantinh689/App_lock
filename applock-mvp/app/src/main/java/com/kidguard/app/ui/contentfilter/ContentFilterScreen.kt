package com.kidguard.app.ui.contentfilter

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.OndemandVideo
import androidx.compose.material.icons.outlined.PublicOff
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kidguard.app.domain.model.BlockedLink
import com.kidguard.app.ui.components.KidModeShieldCard
import com.kidguard.app.ui.components.OfflinePrivacyBadge
import com.kidguard.app.ui.theme.VaultCardShape
import com.kidguard.app.ui.theme.VaultPillShape
import com.kidguard.app.ui.theme.VaultThemeExtras

private val QUICK_PRESETS = listOf(
    "tiktok.com",
    "instagram.com/reels",
    "x.com",
    "reddit.com",
    "twitch.tv"
)

@Composable
fun ContentFilterScreen(
    viewModel: ContentFilterViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val semantic = VaultThemeExtras.semanticColors
    val existingPatterns = state.blockedLinks.map { it.pattern }.toSet()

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
            Column {
                Text(
                    text = "Web & Short Video",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Block browser links, YouTube Shorts & Facebook Reels",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OfflinePrivacyBadge(text = "Local Filter")
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 0. One-Tap Kid Mode Shield
            item(key = "kid_mode_shield") {
                KidModeShieldCard(
                    config = state.securityConfig,
                    detectedGamesCount = state.detectedGamesCount,
                    lockedAppLabels = state.kidModeLockedAppLabels,
                    activeWebRules = state.kidModeWebRules,
                    onToggleKidMode = viewModel::setKidModeEnabled,
                    onSetTimer = viewModel::setKidModeTimer,
                    onUpdateSubOptions = viewModel::updateKidModeSubOptions
                )
            }

            // 1. Short-Form Video Shields (YouTube Shorts & Facebook Reels)
            item(key = "short_form_card") {
                Card(
                    shape = VaultCardShape,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.38f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Short-Form Video Blockers",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        val kidModeBlocksFeeds = state.securityConfig.kidModeEnabled &&
                            state.securityConfig.kidModeBlockShortVideos
                        if (kidModeBlocksFeeds) {
                            Text(
                                text = "Kid Mode includes Shorts and Reels. These switches control what stays blocked after Kid Mode ends.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        ShortFormToggleRow(
                            icon = Icons.Outlined.OndemandVideo,
                            title = "Block YouTube Shorts",
                            subtitle = "Exits vertical Shorts feed in YouTube & blocks youtube.com/shorts in browsers while keeping normal videos open",
                            checked = state.blockYoutubeShorts,
                            onCheckedChange = viewModel::setBlockYoutubeShorts
                        )

                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                        ShortFormToggleRow(
                            icon = Icons.Outlined.VideoLibrary,
                            title = "Block Facebook Reels",
                            subtitle = "Exits Reels player & Reels tab in Facebook / Facebook Lite & blocks facebook.com/reel in browsers",
                            checked = state.blockFacebookReels,
                            onCheckedChange = viewModel::setBlockFacebookReels
                        )
                    }
                }
            }

            // 2. Web Browser Link & Domain Input Card
            item(key = "web_link_input_card") {
                Card(
                    shape = VaultCardShape,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.38f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Web Browser Link & Domain Blocker",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Works across Chrome, Samsung Internet, Firefox, Edge, Brave, Opera, Cốc Cốc, Custom Tabs & in-app WebViews.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = state.inputDraft,
                            onValueChange = viewModel::onInputChanged,
                            placeholder = { Text("e.g. tiktok.com or example.com/path") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Language,
                                    contentDescription = null
                                )
                            },
                            singleLine = true,
                            isError = state.inputError != null,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { viewModel.submitDraftLink() }
                            ),
                            shape = VaultCardShape,
                            modifier = Modifier.fillMaxWidth()
                        )

                        state.inputError?.let { err ->
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = semantic.dangerRed
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Button(
                            onClick = viewModel::submitDraftLink,
                            enabled = state.inputDraft.isNotBlank(),
                            shape = VaultPillShape,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(imageVector = Icons.Outlined.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Add Blocked Link / Domain",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        val availablePresets = QUICK_PRESETS.filter { it !in existingPatterns }
                        if (availablePresets.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Quick-add presets:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            ) {
                                availablePresets.forEach { preset ->
                                    AssistChip(
                                        onClick = { viewModel.quickAddPreset(preset) },
                                        label = { Text("+ $preset") }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (state.blockedLinks.isNotEmpty()) {
                item(key = "blocked_links_header") {
                    Text(
                        text = "Blocked Links & Domains (${state.blockedLinks.count { it.isEnabled }} active)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(
                    items = state.blockedLinks,
                    key = { it.id }
                ) { link ->
                    BlockedLinkItemCard(
                        link = link,
                        onToggle = { enabled -> viewModel.toggleLinkEnabled(link, enabled) },
                        onDelete = { viewModel.deleteLink(link) }
                    )
                }
            }

            if (state.securityConfig.kidModeEnabled && state.kidModeWebRules.isNotEmpty()) {
                item(key = "kid_mode_active_web_rules") {
                    Card(
                        shape = VaultCardShape,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(
                            1.dp,
                            VaultThemeExtras.semanticColors.protectedGreen.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Kid Mode web rules (${state.kidModeWebRules.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = VaultThemeExtras.semanticColors.protectedGreen
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = state.kidModeWebRules.joinToString(separator = " • "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortFormToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(VaultCardShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun BlockedLinkItemCard(
    link: BlockedLink,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val semantic = VaultThemeExtras.semanticColors

    Card(
        shape = VaultCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (link.isEnabled) {
                semantic.protectedGreen.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.PublicOff,
                contentDescription = null,
                tint = if (link.isEnabled) {
                    semantic.protectedGreen
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = link.pattern,
                style = MaterialTheme.typography.titleMedium,
                color = if (link.isEnabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = link.isEnabled,
                onCheckedChange = onToggle
            )
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Remove link",
                    tint = semantic.dangerRed
                )
            }
        }
    }
}
