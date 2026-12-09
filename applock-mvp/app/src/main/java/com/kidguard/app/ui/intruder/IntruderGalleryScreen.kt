package com.kidguard.app.ui.intruder

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraFront
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.kidguard.app.domain.model.IntruderLog
import com.kidguard.app.ui.components.OfflinePrivacyBadge
import com.kidguard.app.ui.theme.VaultCardShape
import com.kidguard.app.ui.theme.VaultDialogShape
import com.kidguard.app.ui.theme.VaultPillShape
import com.kidguard.app.ui.theme.VaultThemeExtras
import java.text.DateFormat
import java.util.Date

@Composable
fun IntruderGalleryScreen(
    viewModel: IntruderGalleryViewModel,
    onNavigateToSettings: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val semantic = VaultThemeExtras.semanticColors
    var selectedLogForPreview by remember { mutableStateOf<IntruderLog?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            shape = VaultDialogShape,
            title = { Text("Wipe Intruder Vault?") },
            text = {
                Text("All encrypted AES-256-GCM intruder photos and attempt records will be permanently erased from internal storage.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        viewModel.clearAllLogs()
                    },
                    shape = VaultPillShape,
                    colors = ButtonDefaults.buttonColors(containerColor = semantic.dangerRed)
                ) {
                    Text("Wipe All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    selectedLogForPreview?.let { activeLog ->
        IntruderPreviewDialog(
            log = activeLog,
            loadPhoto = { viewModel.loadDecryptedPhoto(activeLog) },
            onDelete = {
                viewModel.deleteLog(activeLog)
                selectedLogForPreview = null
            },
            onDismiss = { selectedLogForPreview = null }
        )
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
            Column {
                Text(
                    text = "Intruder Vault",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "AES-256-GCM Encrypted • Private Storage",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (state.logs.isNotEmpty()) {
                IconButton(onClick = { showClearConfirm = true }) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = "Clear all logs",
                        tint = semantic.dangerRed
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (!state.isIntruderCaptureEnabled) {
            Card(
                shape = VaultCardShape,
                colors = CardDefaults.cardColors(
                    containerColor = semantic.warningAmberContainer.copy(alpha = 0.38f)
                ),
                border = BorderStroke(1.dp, semantic.warningAmber.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Intruder Selfie is currently OFF",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Enable silent front-camera capture in Security Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onNavigateToSettings,
                        shape = VaultPillShape
                    ) {
                        Text("Enable")
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        if (state.logs.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(VaultCardShape)
                            .background(semantic.protectedGreenContainer.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = semantic.protectedGreen,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "No Intruders Detected",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "When enabled, VaultGuard silently snaps and encrypts a front-camera photo after ${state.maxAttemptsThreshold} failed unlock attempts.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = state.logs,
                    key = { it.id }
                ) { log ->
                    IntruderLogCard(
                        log = log,
                        loadPhoto = { viewModel.loadDecryptedPhoto(log) },
                        onClick = { selectedLogForPreview = log },
                        onDelete = { viewModel.deleteLog(log) }
                    )
                }
            }
        }
    }
}

@Composable
private fun IntruderLogCard(
    log: IntruderLog,
    loadPhoto: suspend () -> ImageBitmap?,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val semantic = VaultThemeExtras.semanticColors
    var thumbnail by remember(log.id) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(log.id) {
        thumbnail = loadPhoto()
    }

    val formattedTime = remember(log.capturedAtEpochMillis) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(log.capturedAtEpochMillis))
    }

    Card(
        shape = VaultCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, semantic.dangerRed.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val bmp = thumbnail
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = "Intruder capture",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(VaultCardShape)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(VaultCardShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CameraFront,
                        contentDescription = null,
                        tint = semantic.dangerRed
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = log.targetAppLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = VaultPillShape,
                    color = semantic.dangerRedContainer
                ) {
                    Text(
                        text = "${log.failedAttemptsCount} Failed Attempts",
                        style = MaterialTheme.typography.labelSmall,
                        color = semantic.onDangerRedContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }

            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete record",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun IntruderPreviewDialog(
    log: IntruderLog,
    loadPhoto: suspend () -> ImageBitmap?,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val semantic = VaultThemeExtras.semanticColors
    var photo by remember(log.id) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(log.id) {
        photo = loadPhoto()
    }

    val formattedTime = remember(log.capturedAtEpochMillis) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM)
            .format(Date(log.capturedAtEpochMillis))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        shape = VaultDialogShape,
        title = { Text("Intruder Attempt — ${log.targetAppLabel}") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val bmp = photo
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = "Decrypted intruder photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp)
                            .clip(VaultCardShape)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Captured: $formattedTime\nFailed attempts: ${log.failedAttemptsCount}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                OfflinePrivacyBadge(text = "Decrypted in RAM only • Never in MediaStore")
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = VaultPillShape
            ) {
                Text("Close")
            }
        },
        dismissButton = {
            TextButton(onClick = onDelete) {
                Text("Delete", color = semantic.dangerRed)
            }
        }
    )
}
