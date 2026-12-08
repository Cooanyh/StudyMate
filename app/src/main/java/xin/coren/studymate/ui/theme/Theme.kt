package xin.coren.studymate.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import java.io.File

enum class AppThemeMode(val displayName: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色")
}

object AppThemeManager {
    private const val FILE_NAME = "app_theme_mode.txt"

    var currentThemeMode by mutableStateOf(AppThemeMode.SYSTEM)
        private set

    fun init(context: Context) {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) {
            currentThemeMode = AppThemeMode.SYSTEM
            return
        }
        val stored = runCatching { file.readText().trim() }.getOrDefault("")
        currentThemeMode = AppThemeMode.entries.firstOrNull { it.name == stored } ?: AppThemeMode.SYSTEM
    }

    fun setThemeMode(context: Context, mode: AppThemeMode) {
        currentThemeMode = mode
        runCatching {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            file.writeText(mode.name)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Immutable
data class IosColors(
    val isDark: Boolean,
    val primary: Color,
    val tealAccent: Color,
    val green: Color,
    val orange: Color,
    val red: Color,
    val background: Color,
    val card: Color,
    val secondaryCard: Color,
    val tertiaryFill: Color,
    val separator: Color,
    val label: Color,
    val secondaryLabel: Color,
    val tabBar: Color
)

private val LightIosColors = IosColors(
    isDark = false,
    primary = IosBlueLight,
    tealAccent = IosTealLight,
    green = IosGreenLight,
    orange = IosOrangeLight,
    red = IosRedLight,
    background = IosBackgroundLight,
    card = IosCardLight,
    secondaryCard = IosSecondaryCardLight,
    tertiaryFill = IosTertiaryFillLight,
    separator = IosSeparatorLight,
    label = IosLabelLight,
    secondaryLabel = IosSecondaryLabelLight,
    tabBar = IosTabBarLight
)

private val DarkIosColors = IosColors(
    isDark = true,
    primary = IosBlueDark,
    tealAccent = IosTealDark,
    green = IosGreenDark,
    orange = IosOrangeDark,
    red = IosRedDark,
    background = IosBackgroundDark,
    card = IosCardDark,
    secondaryCard = IosSecondaryCardDark,
    tertiaryFill = IosTertiaryFillDark,
    separator = IosSeparatorDark,
    label = IosLabelDark,
    secondaryLabel = IosSecondaryLabelDark,
    tabBar = IosTabBarDark
)

val LocalIosColors = staticCompositionLocalOf { LightIosColors }

private val DarkColorScheme = darkColorScheme(
    primary = IosBlueDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1C2D42),
    onPrimaryContainer = IosBlueDark,
    secondary = IosTealDark,
    onSecondary = Color.White,
    secondaryContainer = IosSecondaryCardDark,
    onSecondaryContainer = Color.White,
    tertiary = IosGreenDark,
    onTertiary = Color.White,
    background = IosBackgroundDark,
    onBackground = IosLabelDark,
    surface = IosCardDark,
    onSurface = IosLabelDark,
    surfaceVariant = IosSecondaryCardDark,
    onSurfaceVariant = IosSecondaryLabelDark,
    surfaceContainerLowest = IosBackgroundDark,
    surfaceContainerLow = IosCardDark,
    surfaceContainer = IosCardDark,
    surfaceContainerHigh = IosSecondaryCardDark,
    surfaceContainerHighest = Color(0xFF3A3A3C),
    outline = IosSeparatorDark,
    outlineVariant = IosSeparatorDark,
    error = IosRedDark,
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = IosBlueLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE5F1FF),
    onPrimaryContainer = IosBlueLight,
    secondary = IosTealLight,
    onSecondary = Color.White,
    secondaryContainer = IosSecondaryCardLight,
    onSecondaryContainer = IosLabelLight,
    tertiary = IosGreenLight,
    onTertiary = Color.White,
    background = IosBackgroundLight,
    onBackground = IosLabelLight,
    surface = IosCardLight,
    onSurface = IosLabelLight,
    surfaceVariant = IosSecondaryCardLight,
    onSurfaceVariant = IosSecondaryLabelLight,
    surfaceContainerLowest = IosCardLight,
    surfaceContainerLow = IosCardLight,
    surfaceContainer = IosCardLight,
    surfaceContainerHigh = IosSecondaryCardLight,
    surfaceContainerHighest = Color(0xFFD8D8DF),
    outline = IosSeparatorLight,
    outlineVariant = IosSeparatorLight,
    error = IosRedLight,
    onError = Color.White
)

val IosShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun StudyMateTheme(
    darkTheme: Boolean = when (AppThemeManager.currentThemeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    },
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val iosColors = if (darkTheme) DarkIosColors else LightIosColors
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            view.context.findActivity()?.window?.let { window ->
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalIosColors provides iosColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = IosShapes,
            typography = Typography,
            content = content
        )
    }
}

