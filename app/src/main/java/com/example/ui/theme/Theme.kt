package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val GhostBrowseColorScheme = darkColorScheme(
    primary = BrowserCyan,
    onPrimary = BrowserOnCyan,
    background = BrowserBg,
    onBackground = BrowserTextPrimary,
    surface = BrowserSurface,
    onSurface = BrowserTextPrimary,
    surfaceVariant = BrowserSurfaceVariant,
    onSurfaceVariant = BrowserTextSecondary,
    outline = BrowserBorder,
    error = BrowserError
)

@Composable
fun GhostBrowseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GhostBrowseColorScheme,
        typography = NovaVaultTypography,
        content = content
    )
}
