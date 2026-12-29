package com.lensora.app.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val Color_NavyOnContainer = androidx.compose.ui.graphics.Color(0xFF0B3A31)
private val Color_SecondaryLight = androidx.compose.ui.graphics.Color(0xFF00838F)

private val DarkColors = darkColorScheme(
    primary = TealPrimary,
    onPrimary = NavyOnPrimary,
    primaryContainer = TealPrimaryDark,
    onPrimaryContainer = Color_NavyOnContainer,
    secondary = TealAccent,
    onSecondary = NavyOnPrimary,
    background = NavyBackground,
    onBackground = NavyOnBackground,
    surface = NavySurface,
    onSurface = NavyOnSurface,
    surfaceVariant = NavySurfaceHigh,
    onSurfaceVariant = NavyOnSurface,
    outline = NavyOutline,
    surfaceContainer = NavySurface,
    surfaceContainerHigh = NavySurfaceHigh,
    surfaceContainerLow = NavySurfaceLow,
    error = NavyError,
    onError = NavyBackground
)


private val LightColors = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = TealAccent,
    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF004D45),
    secondary = Color_SecondaryLight,
    onSecondary = androidx.compose.ui.graphics.Color(0xFF00363F),
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = LightOnSurface,
    outline = LightOutline,
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightSurfaceHigh,
    surfaceContainerLow = LightBackground,
    error = LightError,
    onError = androidx.compose.ui.graphics.Color(0xFFFFFFFF)
)


@Composable
fun LensoraTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = LensoraTypography,
        content = content
    )
}
