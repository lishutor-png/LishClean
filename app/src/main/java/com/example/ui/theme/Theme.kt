package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF66A3FF),
    onPrimary = Color(0xFF092252),
    primaryContainer = Color(0xFF183D82),
    onPrimaryContainer = Color(0xFFD6E6FF),
    secondary = Color(0xFF55C4FF),
    onSecondary = Color(0xFF053552),
    secondaryContainer = Color(0xFF0E4D73),
    onSecondaryContainer = Color(0xFFCDEEFF),
    tertiary = Color(0xFFF5C13A),
    onTertiary = Color(0xFF3E2800),
    tertiaryContainer = Color(0xFF5E3F00),
    onTertiaryContainer = Color(0xFFFFE59A),
    error = Color(0xFFF97066),
    errorContainer = Color(0xFF7A271A),
    onErrorContainer = Color(0xFFFECDCA),
    background = DarkSlateSurface,
    surface = DarkSlateCard,
    surfaceVariant = DarkSlateCardBorder,
    outlineVariant = DarkSlateOutline,
    onBackground = DarkSlateTextPrimary,
    onSurface = DarkSlateTextPrimary,
    onSurfaceVariant = DarkSlateTextSecondary
)

private val LightColorScheme = lightColorScheme(
    primary = TechBluePrimary,
    onPrimary = TechBlueOnPrimary,
    primaryContainer = TechBluePrimaryContainer,
    onPrimaryContainer = TechBlueOnPrimaryContainer,
    secondary = CyanSecondary,
    onSecondary = CyanOnSecondary,
    secondaryContainer = CyanSecondaryContainer,
    onSecondaryContainer = CyanOnSecondaryContainer,
    tertiary = EmeraldTertiary,
    onTertiary = EmeraldOnTertiary,
    tertiaryContainer = EmeraldTertiaryContainer,
    onTertiaryContainer = EmeraldOnTertiaryContainer,
    error = DangerRed,
    errorContainer = DangerRedContainer,
    onErrorContainer = DangerOnRedContainer,
    background = LightSlateBackground,
    surface = LightSlateSurface,
    surfaceVariant = LightSlateCardBorder,
    outlineVariant = LightSlateOutline,
    onBackground = LightSlateTextPrimary,
    onSurface = LightSlateTextPrimary,
    onSurfaceVariant = LightSlateTextSecondary
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false, // Keep consistent LishClean branding colors
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
