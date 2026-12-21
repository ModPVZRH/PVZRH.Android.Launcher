package com.bepinex.android.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.bepinex.android.settings.AppSettings

// Fallback color schemes (used when dynamic color is OFF or unavailable)
internal val LightFallbackColors = lightColorScheme(
    primary = Color(0xFF006B53),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5F5E7),
    onPrimaryContainer = Color(0xFF074F3F),
    secondary = Color(0xFF45655C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDFEDE7),
    onSecondaryContainer = Color(0xFF234139),
    tertiary = Color(0xFF735A28),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE9BC),
    onTertiaryContainer = Color(0xFF49350C),
    error = Color(0xFFB32632),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF1F5F3),
    onBackground = Color(0xFF15251F),
    surface = Color(0xFFF1F5F3),
    onSurface = Color(0xFF15251F),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEAF0ED),
    surfaceContainerHigh = Color(0xFFE4EBE8),
    surfaceContainerHighest = Color(0xFFDDE6E2),
    surfaceVariant = Color(0xFFE4ECE8),
    onSurfaceVariant = Color(0xFF4B5E57),
    outline = Color(0xFF6A7C75),
    outlineVariant = Color(0xFFC9D6D0),
    inverseSurface = Color(0xFF2E3130),
    inverseOnSurface = Color(0xFFEFF1EF),
    inversePrimary = Color(0xFF70DEB8),
    surfaceTint = Color(0xFF006B53)
)

internal val DarkFallbackColors = darkColorScheme(
    primary = Color(0xFF70DEB8),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF134D3E),
    onPrimaryContainer = Color(0xFFADF5D6),
    secondary = Color(0xFFA9CCC0),
    onSecondary = Color(0xFF1B3532),
    secondaryContainer = Color(0xFF293F37),
    onSecondaryContainer = Color(0xFFCCE8DD),
    tertiary = Color(0xFFEAC582),
    onTertiary = Color(0xFF412D04),
    tertiaryContainer = Color(0xFF594419),
    onTertiaryContainer = Color(0xFFFFE9BC),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF101614),
    onBackground = Color(0xFFEEF5F1),
    surface = Color(0xFF101614),
    onSurface = Color(0xFFEEF5F1),
    surfaceContainerLowest = Color(0xFF0B110F),
    surfaceContainerLow = Color(0xFF1C2522),
    surfaceContainer = Color(0xFF222F2A),
    surfaceContainerHigh = Color(0xFF273631),
    surfaceContainerHighest = Color(0xFF31413B),
    surfaceVariant = Color(0xFF2B3934),
    onSurfaceVariant = Color(0xFFB6C9C1),
    outline = Color(0xFF899C93),
    outlineVariant = Color(0xFF41534B),
    inverseSurface = Color(0xFFE1E3E1),
    inverseOnSurface = Color(0xFF2E3130),
    inversePrimary = Color(0xFF006B53),
    surfaceTint = Color(0xFF70DEB8)
)

private val LauncherTypography = Typography().run {
    copy(
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        labelSmall = labelSmall.copy(fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp),
        labelMedium = labelMedium.copy(letterSpacing = 0.sp)
    )
}

@Composable
fun BepInExTheme(
    themeMode: AppSettings.ThemeMode = AppSettings.ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val useDarkTheme = when (themeMode) {
        AppSettings.ThemeMode.DARK -> true
        AppSettings.ThemeMode.LIGHT -> false
        AppSettings.ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (useDarkTheme) dynamicDarkColorScheme(context)
            else dynamicLightColorScheme(context)
        }
        useDarkTheme -> DarkFallbackColors
        else -> LightFallbackColors
    }

    val shapes = Shapes(
        extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
        small = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
        medium = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        large = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(24.dp)
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !useDarkTheme
            insetsController.isAppearanceLightNavigationBars = !useDarkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = shapes,
        typography = LauncherTypography,
        content = content
    )
}
