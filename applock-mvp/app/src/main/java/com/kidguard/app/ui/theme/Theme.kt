package com.kidguard.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalContext

private val DarkSecurityColorScheme = darkColorScheme(
    primary = SecurityTealDark,
    onPrimary = OnSecurityTealDark,
    primaryContainer = SecurityTealContainerDark,
    onPrimaryContainer = OnSecurityTealContainerDark,
    secondary = SecurityBlueDark,
    onSecondary = OnSecurityBlueDark,
    secondaryContainer = SecurityBlueContainerDark,
    onSecondaryContainer = OnSecurityBlueContainerDark,
    background = OledBackgroundDark,
    onBackground = OledOnSurfaceDark,
    surface = OledSurfaceDark,
    onSurface = OledOnSurfaceDark,
    surfaceVariant = OledSurfaceVariantDark,
    onSurfaceVariant = OledOnSurfaceVariantDark,
    outline = OledOutlineDark,
    error = DangerRedDark,
    errorContainer = DangerRedContainerDark,
    onErrorContainer = OnDangerRedContainerDark
)

private val LightSecurityColorScheme = lightColorScheme(
    primary = SecurityTealLight,
    onPrimary = OnSecurityTealLight,
    primaryContainer = SecurityTealContainerLight,
    onPrimaryContainer = OnSecurityTealContainerLight,
    secondary = SecurityBlueLight,
    onSecondary = OnSecurityBlueLight,
    secondaryContainer = SecurityBlueContainerLight,
    onSecondaryContainer = OnSecurityBlueContainerLight,
    background = NeutralBackgroundLight,
    onBackground = NeutralOnSurfaceLight,
    surface = NeutralSurfaceLight,
    onSurface = NeutralOnSurfaceLight,
    surfaceVariant = NeutralSurfaceVariantLight,
    onSurfaceVariant = NeutralOnSurfaceVariantLight,
    outline = NeutralOutlineLight,
    error = DangerRedLight,
    errorContainer = DangerRedContainerLight,
    onErrorContainer = OnDangerRedContainerLight
)

object VaultThemeExtras {
    val semanticColors: VaultSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalVaultSemanticColors.current
}

@Composable
fun VaultGuardTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkSecurityColorScheme
        else -> LightSecurityColorScheme
    }
    val semanticColors = if (darkTheme) DarkVaultSemanticColors else LightVaultSemanticColors

    CompositionLocalProvider(LocalVaultSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VaultGuardTypography,
            shapes = VaultGuardShapes,
            content = content
        )
    }
}
