package com.personal.runtracker.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Woody Cat ctOS editions, mirrored from the desktop theme engine
 * (~/.config/woodycat-theme + ~/.themes/WoodyCat-*).
 *
 * Each edition is a dark ctOS cyber palette with a neon foreground/accent,
 * a contrasting secondary, and a near-black blue/black canvas. The UI layer
 * pairs these palettes with macOS-style clarity: translucent glass surfaces,
 * large rounded corners, generous spacing, clear hierarchy and subtle depth.
 */
enum class WoodyEdition(
    val key: String,
    val label: String,
    val bg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val border: Color,
    val accent: Color,
    val accent2: Color,
    val mint: Color,
    val text: Color,
    val muted: Color,
    val onAccent: Color,
    val warning: Color,
    val danger: Color
) {
    CYAN(
        key = "cyan",
        label = "ctOS Cyan",
        bg = Color(0xFF050910),
        surface = Color(0xFF0A1522),
        surfaceAlt = Color(0xFF102D45),
        border = Color(0xFF1A425F),
        accent = Color(0xFF00F0FF),
        accent2 = Color(0xFFFF0055),
        mint = Color(0xFF00FFAA),
        text = Color(0xFFE2F7FF),
        muted = Color(0xFF7FA8C0),
        onAccent = Color(0xFF021016),
        warning = Color(0xFFFFAA00),
        danger = Color(0xFFFF3377)
    ),
    RED(
        key = "red",
        label = "Crimson Protocol",
        bg = Color(0xFF0C0205),
        surface = Color(0xFF17060C),
        surfaceAlt = Color(0xFF501520),
        border = Color(0xFF70202E),
        accent = Color(0xFFFF003C),
        accent2 = Color(0xFF00F0FF),
        mint = Color(0xFFFF88AA),
        text = Color(0xFFFFE4EA),
        muted = Color(0xFFBE8794),
        onAccent = Color(0xFFFFFFFF),
        warning = Color(0xFFFFAA00),
        danger = Color(0xFFFF3366)
    ),
    AMBER(
        key = "amber",
        label = "Solar Amber",
        bg = Color(0xFF0E0701),
        surface = Color(0xFF1A0F03),
        surfaceAlt = Color(0xFF4D3008),
        border = Color(0xFF6D4510),
        accent = Color(0xFFFFAA00),
        accent2 = Color(0xFFFF0055),
        mint = Color(0xFFFFC233),
        text = Color(0xFFFFF2DE),
        muted = Color(0xFFB89A6A),
        onAccent = Color(0xFF1A0F03),
        warning = Color(0xFFFF7733),
        danger = Color(0xFFFF3377)
    ),
    GREEN(
        key = "green",
        label = "Toxic Matrix",
        bg = Color(0xFF020A04),
        surface = Color(0xFF06170C),
        surfaceAlt = Color(0xFF0A3D18),
        border = Color(0xFF125527),
        accent = Color(0xFF00FF88),
        accent2 = Color(0xFFFF0055),
        mint = Color(0xFF55FFAA),
        text = Color(0xFFDFFFE9),
        muted = Color(0xFF6FAF8A),
        onAccent = Color(0xFF021A0C),
        warning = Color(0xFFFFAA00),
        danger = Color(0xFFFF3377)
    ),
    PURPLE(
        key = "purple",
        label = "Neon Ultraviolet",
        bg = Color(0xFF09010E),
        surface = Color(0xFF13041C),
        surfaceAlt = Color(0xFF370754),
        border = Color(0xFF4E1475),
        accent = Color(0xFFBF00FF),
        accent2 = Color(0xFF00F0FF),
        mint = Color(0xFFD44DFF),
        text = Color(0xFFF5E4FF),
        muted = Color(0xFFA57ABD),
        onAccent = Color(0xFFFFFFFF),
        warning = Color(0xFFFFAA00),
        danger = Color(0xFF00F0FF)
    ),
    MONO(
        key = "mono",
        label = "Mono Terminal",
        bg = Color(0xFF000000),
        surface = Color(0xFF0D0D0D),
        surfaceAlt = Color(0xFF3A3A3A),
        border = Color(0xFF3A3A3A),
        accent = Color(0xFFE8E8E8),
        accent2 = Color(0xFFBDBDBD),
        mint = Color(0xFFFFFFFF),
        text = Color(0xFFF5F5F5),
        muted = Color(0xFF9A9A9A),
        onAccent = Color(0xFF000000),
        warning = Color(0xFFD0D0D0),
        danger = Color(0xFF8C8C8C)
    );

    companion object {
        fun fromKey(key: String?): WoodyEdition =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: CYAN
    }
}

val LocalWoodyEdition = staticCompositionLocalOf { WoodyEdition.CYAN }

/** Legacy aliases kept so older call sites keep compiling while UI migrates to the palette. */
val CoralOrange = Color(0xFFFF0055)
val DeepNavy = Color(0xFF050910)
val SlateSurface = Color(0xFF050910)
val EmeraldGreen = Color(0xFF00FFAA)
val AmberWarn = Color(0xFFFFAA00)
val CrimsonRed = Color(0xFFFF3377)
val ElectricBlue = Color(0xFF00F0FF)

private val Mono = FontFamily.Monospace

private val WoodyTypography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = Mono, fontWeight = FontWeight.ExtraBold),
        displayMedium = base.displayMedium.copy(fontFamily = Mono, fontWeight = FontWeight.ExtraBold),
        displaySmall = base.displaySmall.copy(fontFamily = Mono, fontWeight = FontWeight.Bold),
        headlineLarge = base.headlineLarge.copy(fontFamily = Mono, fontWeight = FontWeight.Bold),
        headlineMedium = base.headlineMedium.copy(fontFamily = Mono, fontWeight = FontWeight.Bold),
        headlineSmall = base.headlineSmall.copy(fontFamily = Mono, fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontFamily = Mono, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp),
        labelMedium = base.labelMedium.copy(fontFamily = Mono, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
        labelSmall = base.labelSmall.copy(fontFamily = Mono, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
    )
}

@Composable
fun RunTrackerTheme(
    edition: WoodyEdition = WoodyEdition.CYAN,
    content: @Composable () -> Unit
) {
    val p = edition
    val scheme = darkColorScheme(
        primary = p.accent,
        onPrimary = p.onAccent,
        primaryContainer = p.accent.copy(alpha = 0.18f),
        onPrimaryContainer = p.accent,
        secondary = p.accent2,
        onSecondary = p.onAccent,
        secondaryContainer = p.accent2.copy(alpha = 0.18f),
        onSecondaryContainer = p.accent2,
        tertiary = p.mint,
        onTertiary = p.onAccent,
        background = p.bg,
        onBackground = p.text,
        surface = p.surface,
        onSurface = p.text,
        surfaceVariant = p.surfaceAlt,
        onSurfaceVariant = p.muted,
        outline = p.border,
        error = p.danger,
        onError = Color.White
    )
    CompositionLocalProvider(LocalWoodyEdition provides edition) {
        MaterialTheme(
            colorScheme = scheme,
            typography = WoodyTypography,
            content = content
        )
    }
}

/** Convenience tabular-number style used by live metrics. */
val TabularTextStyle = TextStyle(fontFeatureSettings = "tnum")
