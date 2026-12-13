package io.github.katibang.app

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

private val dark = darkColorScheme(
    primary = Color(0xFFFFB59A), onPrimary = Color(0xFF561F08),
    primaryContainer = Color(0xFF73341C), onPrimaryContainer = Color(0xFFFFDBCE),
    secondaryContainer = Color(0xFF5D4036), onSecondaryContainer = Color(0xFFFFDBCE),
    tertiary = Color(0xFF9DD6AE),
    background = Color(0xFF0F131B), onBackground = Color(0xFFE2E2EC),
    surface = Color(0xFF0F131B), onSurface = Color(0xFFE2E2EC), onSurfaceVariant = Color(0xFFC3C6D4),
    surfaceContainerLow = Color(0xFF171C26), surfaceContainer = Color(0xFF1B212C),
    surfaceContainerHigh = Color(0xFF252C39), surfaceContainerHighest = Color(0xFF303847),
)

private val light = lightColorScheme(
    primary = Color(0xFF9B4522), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBCE), onPrimaryContainer = Color(0xFF380D00),
    secondaryContainer = Color(0xFFFFDBCE), onSecondaryContainer = Color(0xFF2C160E),
    tertiary = Color(0xFF286A45),
    background = Color(0xFFFFF8F6), surface = Color(0xFFFFF8F6),
)

private val zain = FontFamily(Font(R.font.zain_regular), Font(R.font.zain_bold, FontWeight.Bold))

private val type = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontWeight = FontWeight.Bold),
        headlineLarge = headlineLarge.copy(fontFamily = zain, fontWeight = FontWeight.Bold),
        headlineMedium = headlineMedium.copy(fontFamily = zain, fontWeight = FontWeight.Bold),
        headlineSmall = headlineSmall.copy(fontFamily = zain, fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontFamily = zain, fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontFamily = zain, fontWeight = FontWeight.Bold),
    )
}

@Composable
fun AppTheme(prefs: Prefs, version: Int, content: @Composable () -> Unit) {
    // Reading `version` makes the theme follow settings changes.
    val theme = version.let { prefs.theme }
    val isDark = theme == Theme.Dark || (theme == Theme.System && isSystemInDarkTheme())
    val context = LocalContext.current
    val colors = if (prefs.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (isDark) dark else light
    val window = (context as? android.app.Activity)?.window
    if (window != null) {
        androidx.compose.runtime.SideEffect {
            androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }
    MaterialTheme(colorScheme = colors, typography = type, content = content)
}
