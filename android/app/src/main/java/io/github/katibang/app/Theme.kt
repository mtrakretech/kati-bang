package io.github.katibang.app

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp

private val dark = darkColorScheme(
    primary = Color(0xFFFFB68F), onPrimary = Color(0xFF532200),
    primaryContainer = Color(0xFF6E3310), onPrimaryContainer = Color(0xFFFFDBC9),
    secondary = Color(0xFFBFC6FF), onSecondary = Color(0xFF242D64),
    secondaryContainer = Color(0xFF343D78), onSecondaryContainer = Color(0xFFE0E0FF),
    tertiary = Color(0xFF7FDBB6), onTertiary = Color(0xFF00382A),
    tertiaryContainer = Color(0xFF12503E), onTertiaryContainer = Color(0xFFB8F5D8),
    background = Color(0xFF0B0E1A), onBackground = Color(0xFFE5E5F2),
    surface = Color(0xFF0B0E1A), onSurface = Color(0xFFE5E5F2),
    surfaceVariant = Color(0xFF2A2F48), onSurfaceVariant = Color(0xFFBDC0D6),
    surfaceContainerLowest = Color(0xFF080A13), surfaceContainerLow = Color(0xFF121628),
    surfaceContainer = Color(0xFF171B30), surfaceContainerHigh = Color(0xFF20253E),
    surfaceContainerHighest = Color(0xFF2A304C),
    outline = Color(0xFF878BA5), outlineVariant = Color(0xFF333955),
)

private val light = lightColorScheme(
    primary = Color(0xFF9C4A1C), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBC9), onPrimaryContainer = Color(0xFF341000),
    secondary = Color(0xFF4C5592), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0E0FF), onSecondaryContainer = Color(0xFF060F4B),
    tertiary = Color(0xFF1D6B52), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFB8F5D8), onTertiaryContainer = Color(0xFF002117),
    background = Color(0xFFFAF8FF), surface = Color(0xFFFAF8FF),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF4F2FC),
    surfaceContainer = Color(0xFFEEECF8), surfaceContainerHigh = Color(0xFFE8E6F3),
    surfaceContainerHighest = Color(0xFFE2E1EE), outlineVariant = Color(0xFFC7C5D6),
)

/** The hero follows the sky of the prayer being waited for. Text on it is always white. */
fun sky(prayer: String?): Brush = Brush.linearGradient(
    when (prayer) {
        "fajr" -> listOf(Color(0xFF141B46), Color(0xFF4A3B78), Color(0xFF9A5A7A))
        "dhuhr" -> listOf(Color(0xFF12477C), Color(0xFF2A78B0), Color(0xFF4FA3B8))
        "asr" -> listOf(Color(0xFF5B3A1E), Color(0xFFB0662A), Color(0xFFD99A45))
        "maghrib" -> listOf(Color(0xFF3A1D52), Color(0xFF9A3D5E), Color(0xFFE0743F))
        else -> listOf(Color(0xFF0D1030), Color(0xFF232A63), Color(0xFF45397A))
    },
)

/** Sorani text with numbers has to be told it reads right to left. */
val TextStyle.rtl get() = copy(textDirection = TextDirection.Rtl)

/** Digits of equal width, so countdowns do not jitter. */
val TextStyle.tabular get() = copy(fontFeatureSettings = "tnum")

private fun typography(font: AppFont, scale: Float) = Typography().run {
    // Each font runs a little bigger or smaller, so sizes are evened out, then scaled.
    val factor = font.scale * scale
    fun TextStyle.set(bold: Boolean = false) = copy(
        fontFamily = font.family ?: fontFamily,
        fontSize = fontSize * factor,
        lineHeight = lineHeight * factor,
        fontWeight = if (bold) FontWeight.Bold else fontWeight,
        letterSpacing = TextStyle.Default.letterSpacing,
    )
    Typography(
        displayLarge = displayLarge.set(true), displayMedium = displayMedium.set(true),
        displaySmall = displaySmall.set(true), headlineLarge = headlineLarge.set(true),
        headlineMedium = headlineMedium.set(true), headlineSmall = headlineSmall.set(true),
        titleLarge = titleLarge.set(true), titleMedium = titleMedium.set(true), titleSmall = titleSmall.set(true),
        bodyLarge = bodyLarge.set(), bodyMedium = bodyMedium.set(), bodySmall = bodySmall.set(),
        labelLarge = labelLarge.set(true), labelMedium = labelMedium.set(), labelSmall = labelSmall.set(),
    )
}

/** Everything about how text looks: language, digits, fonts and size. */
data class Look(
    val lang: Lang,
    val eastern: Boolean,
    val arabicFont: String,
    val latinFont: String,
    val quranFont: String,
    val scale: Int,
) {
    companion object {
        fun of(prefs: Prefs) = Look(
            prefs.language, prefs.easternDigits, prefs.arabicFont, prefs.latinFont, prefs.quranFont, prefs.textScale,
        )
    }
}

val LocalQuranFont = staticCompositionLocalOf<FontFamily> { FontFamily.Serif }

private val shapes = Shapes(
    small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun AppTheme(theme: Theme, dynamic: Boolean, look: Look? = null, content: @Composable () -> Unit) {
    val isDark = theme == Theme.Dark || (theme == Theme.System && isSystemInDarkTheme())
    val context = LocalContext.current
    val colors = if (dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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
    GoogleFonts.load(context)
    val style = look ?: remember { Look.of(Prefs(context)) }
    val type = remember(style) { typography(uiFont(style.lang, style.arabicFont, style.latinFont), style.scale / 100f) }
    val loc = remember(style) { Loc(style.lang, style.eastern) }
    CompositionLocalProvider(
        LocalLoc provides loc,
        LocalLayoutDirection provides if (style.lang.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
        LocalQuranFont provides (quranFont(style.quranFont).family ?: FontFamily.Serif),
    ) {
        MaterialTheme(colorScheme = colors, typography = type, shapes = shapes, content = content)
    }
}
