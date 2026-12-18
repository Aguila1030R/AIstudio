package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val BlueChatDarkColorScheme =
  darkColorScheme(
    primary = ElectricBlue,
    onPrimary = Color.White,
    primaryContainer = ElectricBlueContainer,
    onPrimaryContainer = ElectricBlueBright,
    secondary = CyanAccent,
    onSecondary = MidnightBackground,
    secondaryContainer = MidnightSurfaceHigh,
    onSecondaryContainer = TextPrimary,
    tertiary = ElectricBlueBright,
    onTertiary = MidnightBackground,
    background = MidnightBackground,
    onBackground = TextPrimary,
    surface = MidnightSurface,
    onSurface = TextPrimary,
    surfaceVariant = MidnightSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = MidnightBackground,
    surfaceContainerLow = MidnightSurface,
    surfaceContainer = MidnightSurfaceHigh,
    surfaceContainerHigh = MidnightSurfaceHighest,
    outline = MidnightOutline,
    outlineVariant = MidnightOutlineSubtle,
    error = StatusDisconnected,
    onError = Color.White,
    errorContainer = StatusDisconnectedContainer,
    onErrorContainer = Color(0xFFFCA5A5),
  )

val BlueChatShapes =
  Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
  )

@Composable
fun BlueChatTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = BlueChatDarkColorScheme,
    typography = BlueChatTypography,
    shapes = BlueChatShapes,
    content = content,
  )
}
