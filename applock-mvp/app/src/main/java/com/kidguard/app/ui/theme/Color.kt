package com.kidguard.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Primary Brand: Deep Security Slate Teal & Trust Blue
val SecurityTealLight = Color(0xFF0F766E)
val OnSecurityTealLight = Color(0xFFFFFFFF)
val SecurityTealContainerLight = Color(0xFFCCFBF1)
val OnSecurityTealContainerLight = Color(0xFF042F2E)

val SecurityTealDark = Color(0xFF2DD4BF)
val OnSecurityTealDark = Color(0xFF042F2E)
val SecurityTealContainerDark = Color(0xFF115E59)
val OnSecurityTealContainerDark = Color(0xFFCCFBF1)

// Secondary: Deep Security Blue
val SecurityBlueLight = Color(0xFF1D4ED8)
val OnSecurityBlueLight = Color(0xFFFFFFFF)
val SecurityBlueContainerLight = Color(0xFFDBEAFE)
val OnSecurityBlueContainerLight = Color(0xFF1E3A8A)

val SecurityBlueDark = Color(0xFF60A5FA)
val OnSecurityBlueDark = Color(0xFF0B2559)
val SecurityBlueContainerDark = Color(0xFF1E3A8A)
val OnSecurityBlueContainerDark = Color(0xFFDBEAFE)

// Crisp Neutral Grays (Light Mode)
val NeutralBackgroundLight = Color(0xFFF8FAFC)
val NeutralSurfaceLight = Color(0xFFFFFFFF)
val NeutralSurfaceVariantLight = Color(0xFFF1F5F9)
val NeutralOutlineLight = Color(0xFFCBD5E1)
val NeutralOnSurfaceLight = Color(0xFF0F172A)
val NeutralOnSurfaceVariantLight = Color(0xFF475569)

// Deep OLED-Friendly Charcoal (Dark Mode)
val OledBackgroundDark = Color(0xFF070A0F)
val OledSurfaceDark = Color(0xFF0F141D)
val OledSurfaceVariantDark = Color(0xFF182130)
val OledOutlineDark = Color(0xFF2A364B)
val OledOnSurfaceDark = Color(0xFFF8FAFC)
val OledOnSurfaceVariantDark = Color(0xFF94A3B8)

// Semantic Security Colors
val ProtectedGreenLight = Color(0xFF059669)
val ProtectedGreenContainerLight = Color(0xFFD1FAE5)
val OnProtectedGreenContainerLight = Color(0xFF064E3B)

val ProtectedGreenDark = Color(0xFF10B981)
val ProtectedGreenContainerDark = Color(0xFF064E3B)
val OnProtectedGreenContainerDark = Color(0xFFA7F3D0)

val WarningAmberLight = Color(0xFFD97706)
val WarningAmberContainerLight = Color(0xFFFEF3C7)
val OnWarningAmberContainerLight = Color(0xFF78350F)

val WarningAmberDark = Color(0xFFF59E0B)
val WarningAmberContainerDark = Color(0xFF451A03)
val OnWarningAmberContainerDark = Color(0xFFFDE68A)

val DangerRedLight = Color(0xFFDC2626)
val DangerRedContainerLight = Color(0xFFFEE2E2)
val OnDangerRedContainerLight = Color(0xFF7F1D1D)

val DangerRedDark = Color(0xFFEF4444)
val DangerRedContainerDark = Color(0xFF450A0A)
val OnDangerRedContainerDark = Color(0xFFFECACA)

@Immutable
data class VaultSemanticColors(
    val protectedGreen: Color,
    val protectedGreenContainer: Color,
    val onProtectedGreenContainer: Color,
    val warningAmber: Color,
    val warningAmberContainer: Color,
    val onWarningAmberContainer: Color,
    val dangerRed: Color,
    val dangerRedContainer: Color,
    val onDangerRedContainer: Color
)

val LightVaultSemanticColors = VaultSemanticColors(
    protectedGreen = ProtectedGreenLight,
    protectedGreenContainer = ProtectedGreenContainerLight,
    onProtectedGreenContainer = OnProtectedGreenContainerLight,
    warningAmber = WarningAmberLight,
    warningAmberContainer = WarningAmberContainerLight,
    onWarningAmberContainer = OnWarningAmberContainerLight,
    dangerRed = DangerRedLight,
    dangerRedContainer = DangerRedContainerLight,
    onDangerRedContainer = OnDangerRedContainerLight
)

val DarkVaultSemanticColors = VaultSemanticColors(
    protectedGreen = ProtectedGreenDark,
    protectedGreenContainer = ProtectedGreenContainerDark,
    onProtectedGreenContainer = OnProtectedGreenContainerDark,
    warningAmber = WarningAmberDark,
    warningAmberContainer = WarningAmberContainerDark,
    onWarningAmberContainer = OnWarningAmberContainerDark,
    dangerRed = DangerRedDark,
    dangerRedContainer = DangerRedContainerDark,
    onDangerRedContainer = OnDangerRedContainerDark
)

val LocalVaultSemanticColors = staticCompositionLocalOf { DarkVaultSemanticColors }
