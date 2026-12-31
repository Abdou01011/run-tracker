package com.personal.runtracker.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CoralOrange = Color(0xFFFF4D00)
val DeepNavy = Color(0xFF0F172A)
val SlateSurface = Color(0xFFF8FAFC)
val EmeraldGreen = Color(0xFF10B981)
val AmberWarn = Color(0xFFF59E0B)
val CrimsonRed = Color(0xFFEF4444)
val ElectricBlue = Color(0xFF2563EB)

private val AppColorScheme = lightColorScheme(
    primary = CoralOrange,
    onPrimary = Color.White,
    secondary = ElectricBlue,
    onSecondary = Color.White,
    tertiary = EmeraldGreen,
    background = SlateSurface,
    surface = Color.White,
    onBackground = DeepNavy,
    onSurface = DeepNavy,
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF475569),
    error = CrimsonRed
)

@Composable
fun RunTrackerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppColorScheme,
        content = content
    )
}
