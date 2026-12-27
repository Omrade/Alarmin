package com.omrade.alarmin.expressive

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

internal const val APPEARANCE_PREFS = "alarmin_expressive"
internal const val APPEARANCE_MODE = "appearance_mode"
internal const val WALLPAPER_COLORS = "wallpaper_colors"

internal fun tr(english: String, russian: String): String =
    if (Locale.getDefault().language == "ru") russian else english

private val Dawn = lightColorScheme(
    primary = Color(0xFF3B557C), onPrimary = Color.White,
    primaryContainer = Color(0xFFD7E3FF), onPrimaryContainer = Color(0xFF10294F),
    secondary = Color(0xFF326657), onSecondary = Color.White,
    secondaryContainer = Color(0xFFBDEDDD), onSecondaryContainer = Color(0xFF113E33),
    tertiary = Color(0xFF785900), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDF95), onTertiaryContainer = Color(0xFF392900),
    background = Color(0xFFF9F9FF), onBackground = Color(0xFF171B25),
    surface = Color(0xFFF9F9FF), onSurface = Color(0xFF171B25),
    surfaceVariant = Color(0xFFDFE5F0), onSurfaceVariant = Color(0xFF424958),
    surfaceContainerLow = Color(0xFFF0F3FB), surfaceContainer = Color(0xFFEBEEF7),
    surfaceContainerHigh = Color(0xFFE5E9F3), surfaceContainerHighest = Color(0xFFDEE4EF),
    outline = Color(0xFF707887), outlineVariant = Color(0xFFBFC7D6),
)

private val Dusk = darkColorScheme(
    primary = Color(0xFFB3CAFA), onPrimary = Color(0xFF1D3559),
    primaryContainer = Color(0xFF344C72), onPrimaryContainer = Color(0xFFD7E3FF),
    secondary = Color(0xFFA3D3C4), onSecondary = Color(0xFF143D33),
    secondaryContainer = Color(0xFF285449), onSecondaryContainer = Color(0xFFBDEDDD),
    tertiary = Color(0xFFF5C967), onTertiary = Color(0xFF402C00),
    tertiaryContainer = Color(0xFF5C4300), onTertiaryContainer = Color(0xFFFFDF95),
    background = Color(0xFF11141D), onBackground = Color(0xFFE3E7F2),
    surface = Color(0xFF11141D), onSurface = Color(0xFFE3E7F2),
    surfaceVariant = Color(0xFF3C4453), onSurfaceVariant = Color(0xFFC1C9D8),
    surfaceContainerLow = Color(0xFF191D27), surfaceContainer = Color(0xFF1D222D),
    surfaceContainerHigh = Color(0xFF272D39), surfaceContainerHighest = Color(0xFF313744),
    outline = Color(0xFF9099AA), outlineVariant = Color(0xFF414B5C),
)

private val AlarminType = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 60.sp, lineHeight = 65.sp,
        letterSpacing = (-2).sp, fontFeatureSettings = "tnum"),
    displayMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 47.sp, lineHeight = 52.sp,
        letterSpacing = (-1.5).sp, fontFeatureSettings = "tnum"),
    headlineLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 38.sp,
        letterSpacing = (-0.75).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
)

private val AlarminShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AlarminTheme(onDarkChanged: (Boolean) -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences(APPEARANCE_PREFS, Context.MODE_PRIVATE) }
    var mode by remember(preferences) { mutableStateOf(preferences.getString(APPEARANCE_MODE, "system")) }
    var dynamic by remember(preferences) { mutableStateOf(preferences.getBoolean(WALLPAPER_COLORS, true)) }
    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { settings, key ->
            if (key == APPEARANCE_MODE) mode = settings.getString(key, "system")
            if (key == WALLPAPER_COLORS) dynamic = settings.getBoolean(key, true)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val dark = when (mode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val configuration = LocalConfiguration.current
    val colors = remember(context, configuration, dynamic, dark) {
        when {
            android.os.Build.VERSION.SDK_INT >= 31 && dynamic && dark -> dynamicDarkColorScheme(context)
            android.os.Build.VERSION.SDK_INT >= 31 && dynamic -> dynamicLightColorScheme(context)
            dark -> Dusk
            else -> Dawn
        }
    }
    LaunchedEffect(context, dark) { onDarkChanged(dark) }
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = remember { MotionScheme.expressive() },
        typography = AlarminType,
        shapes = AlarminShapes,
        content = content,
    )
}
