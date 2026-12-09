package com.kidguard.app.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Consistent M3 Security Geometry:
 * - 16.dp for standard cards & input surfaces
 * - 24.dp for modal dialogs & bottom sheets
 * - Full pill (`CircleShape`) for primary CTAs and status badges
 */
val VaultGuardShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

val VaultCardShape = RoundedCornerShape(16.dp)
val VaultDialogShape = RoundedCornerShape(24.dp)
val VaultPillShape = CircleShape
