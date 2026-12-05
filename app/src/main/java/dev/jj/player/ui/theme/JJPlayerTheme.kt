package dev.jj.player.ui.theme

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jj.player.data.AppThemeMode

@Immutable
data class JJColors(
    val isDark: Boolean,
    val canvas: Color,
    val controlBar: Color,
    val card: Color,
    val flyout: Color,
    val overlaySurface: Color,
    val tooltipBg: Color,
    val divider: Color,
    val cardBorder: Color,
    val flyoutBorder: Color,
    val subtleHover: Color,
    val subtlePress: Color,
    val controlRest: Color,
    val controlHover: Color,
    val controlPress: Color,
    val controlBorder: Color,
    val accent: Color,
    val accentHover: Color,
    val accentPress: Color,
    val accentSubtle: Color,
    val onAccent: Color,
    val seeking: Color,
    val trackBg: Color,
    val trackDisabled: Color,
    val thumbBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val textDisabled: Color,
    val errorBg: Color,
    val errorBorder: Color,
    val errorIcon: Color
)

val JJDarkColors = JJColors(
    isDark = true,
    canvas = Color(0xFF141414),
    controlBar = Color(0xFF202020),
    card = Color(0xFF242424),
    flyout = Color(0xFF2B2B2B),
    overlaySurface = Color(0xFF1C1C1C).copy(alpha = 0.92f),
    tooltipBg = Color(0xFF2C2C2C),
    divider = Color.White.copy(alpha = 0.08f),
    cardBorder = Color.White.copy(alpha = 0.09f),
    flyoutBorder = Color.White.copy(alpha = 0.14f),
    subtleHover = Color.White.copy(alpha = 0.08f),
    subtlePress = Color.White.copy(alpha = 0.045f),
    controlRest = Color.White.copy(alpha = 0.075f),
    controlHover = Color.White.copy(alpha = 0.13f),
    controlPress = Color.White.copy(alpha = 0.055f),
    controlBorder = Color.White.copy(alpha = 0.11f),
    accent = Color(0xFF60CDFF),
    accentHover = Color(0xFF78D7FF),
    accentPress = Color(0xFF4CC2FF),
    accentSubtle = Color(0xFF60CDFF).copy(alpha = 0.14f),
    onAccent = Color.Black,
    seeking = Color(0xFFFFC845),
    trackBg = Color.White.copy(alpha = 0.22f),
    trackDisabled = Color.White.copy(alpha = 0.10f),
    thumbBorder = Color.White.copy(alpha = 0.16f),
    textPrimary = Color(0xFFF3F3F3),
    textSecondary = Color(0xFFA8A8A8),
    textTertiary = Color(0xFF787878),
    textDisabled = Color.White.copy(alpha = 0.34f),
    errorBg = Color(0xFF442726),
    errorBorder = Color(0xFF703937),
    errorIcon = Color(0xFFFF99A4)
)

private val Slate = Color(0xFF192435)

val JJLightColors = JJColors(
    isDark = false,
    canvas = Color(0xFFF6F7F9),
    controlBar = Color(0xFFECEFF3),
    card = Color.White,
    flyout = Color(0xFFFDFDFE),
    overlaySurface = Color(0xFFF5F7FA).copy(alpha = 0.92f),
    tooltipBg = Color.White,
    divider = Slate.copy(alpha = 0.10f),
    cardBorder = Slate.copy(alpha = 0.12f),
    flyoutBorder = Slate.copy(alpha = 0.18f),
    subtleHover = Slate.copy(alpha = 0.07f),
    subtlePress = Slate.copy(alpha = 0.12f),
    controlRest = Slate.copy(alpha = 0.07f),
    controlHover = Slate.copy(alpha = 0.12f),
    controlPress = Slate.copy(alpha = 0.16f),
    controlBorder = Slate.copy(alpha = 0.13f),
    accent = Color(0xFF006FA8),
    accentHover = Color(0xFF006195),
    accentPress = Color(0xFF005883),
    accentSubtle = Color(0xFF006FA8).copy(alpha = 0.12f),
    onAccent = Color.White,
    seeking = Color(0xFF945B00),
    trackBg = Slate.copy(alpha = 0.22f),
    trackDisabled = Slate.copy(alpha = 0.12f),
    thumbBorder = Slate.copy(alpha = 0.16f),
    textPrimary = Slate,
    textSecondary = Color(0xFF485769),
    textTertiary = Color(0xFF657285),
    textDisabled = Slate.copy(alpha = 0.50f),
    errorBg = Color(0xFFFFF0F0),
    errorBorder = Color(0xFFE8BABD),
    errorIcon = Color(0xFFA62C40)
)

val LocalJJColors = staticCompositionLocalOf { JJDarkColors }

object JJTheme {
    val colors: JJColors
        @Composable @ReadOnlyComposable get() = LocalJJColors.current
}

val JJShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(12.dp)
)

val JJTypography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontSize = 24.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontWeight = FontWeight.Normal),
        bodyMedium = bodyMedium.copy(fontWeight = FontWeight.Normal),
        bodySmall = bodySmall.copy(fontWeight = FontWeight.Normal),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = labelMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = labelSmall.copy(fontWeight = FontWeight.SemiBold)
    )
}

val JJTabularStyle = TextStyle(fontFeatureSettings = "tnum")

private fun JJColors.materialScheme() = (if (isDark) darkColorScheme() else lightColorScheme()).copy(
    primary = accent,
    onPrimary = onAccent,
    primaryContainer = accentSubtle,
    onPrimaryContainer = accent,
    inversePrimary = if (isDark) JJLightColors.accent else JJDarkColors.accent,
    secondary = accent,
    onSecondary = onAccent,
    secondaryContainer = accentSubtle,
    onSecondaryContainer = accent,
    tertiary = accent,
    onTertiary = onAccent,
    tertiaryContainer = accentSubtle,
    onTertiaryContainer = accent,
    background = canvas,
    onBackground = textPrimary,
    surface = canvas,
    onSurface = textPrimary,
    surfaceVariant = card,
    onSurfaceVariant = textSecondary,
    surfaceTint = Color.Transparent,
    inverseSurface = if (isDark) JJLightColors.card else JJDarkColors.card,
    inverseOnSurface = if (isDark) JJLightColors.textPrimary else JJDarkColors.textPrimary,
    error = errorIcon,
    onError = if (isDark) Color.Black else Color.White,
    errorContainer = errorBg,
    onErrorContainer = textPrimary,
    outline = flyoutBorder,
    outlineVariant = divider,
    scrim = Color.Black,
    surfaceBright = flyout,
    surfaceDim = canvas,
    surfaceContainerLowest = canvas,
    surfaceContainerLow = controlBar,
    surfaceContainer = card,
    surfaceContainerHigh = flyout,
    surfaceContainerHighest = flyout
)

private val DarkScheme = JJDarkColors.materialScheme()
private val LightScheme = JJLightColors.materialScheme()

@Composable
fun JJPlayerTheme(themeMode: AppThemeMode = AppThemeMode.DARK, content: @Composable () -> Unit) {
    val isDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    CompositionLocalProvider(LocalJJColors provides if (isDark) JJDarkColors else JJLightColors) {
        MaterialTheme(
            colorScheme = if (isDark) DarkScheme else LightScheme,
            shapes = JJShapes,
            typography = JJTypography,
            content = content
        )
    }
}

@Composable
internal fun JJSystemBars(activity: ComponentActivity) {
    val isDark = JJTheme.colors.isDark
    DisposableEffect(activity, isDark) {
        activity.applyJJSystemBars(isDark)
        onDispose { }
    }
}

internal fun ComponentActivity.applyJJSystemBars(isDark: Boolean = true) {
    val transparent = Color.Transparent.toArgb()
    val style = if (isDark) {
        SystemBarStyle.dark(transparent)
    } else {
        SystemBarStyle.light(transparent, JJDarkColors.canvas.toArgb())
    }
    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
}
