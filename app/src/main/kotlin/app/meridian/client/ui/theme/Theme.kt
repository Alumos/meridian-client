package app.meridian.client.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import app.meridian.client.container
import ui.feice.mochi.theme.MochiGlass
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.darkColorScheme
import ui.feice.mochi.theme.defaultTextStyles
import ui.feice.mochi.theme.dynamicMochiColorScheme
import ui.feice.mochi.theme.lightColorScheme
import ui.feice.mochi.theme.mochiGlassMaterials

enum class ThemeMode(val label: String) { System("跟随系统"), Light("浅色"), Dark("深色") }

/** How the app looks; changes show at once on every screen. */
class AppLook(context: Context) {
    private val prefs = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    var theme by mutableStateOf(ThemeMode.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: ThemeMode.System)
        private set

    /** Colors from the wallpaper, where the system has them. */
    var dynamicColor by mutableStateOf(prefs.getBoolean("dynamic_color", true))
        private set

    fun chooseTheme(mode: ThemeMode) {
        theme = mode
        prefs.edit { putString("theme", mode.name) }
    }

    fun useDynamicColor(on: Boolean) {
        dynamicColor = on
        prefs.edit { putBoolean("dynamic_color", on) }
    }

    companion object {
        val hasDynamicColor: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }
}

/**
 * The library's own bars, menus and rows are set in Apple's sizes (17, 15 and 13), while its other
 * styles come in Material's sizes and letter spacing, and look like another font next to them. These
 * put all of them on the one scale.
 */
private val Type = defaultTextStyles().run {
    fun TextStyle.at(size: Int, line: Int, weight: FontWeight) =
        copy(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = 0.sp)
    copy(
        headlineLarge = headlineLarge.at(28, 34, FontWeight.Bold),
        headlineMedium = headlineMedium.at(24, 30, FontWeight.Bold),
        headlineSmall = headlineSmall.at(22, 28, FontWeight.Bold),
        titleLarge = titleLarge.at(20, 25, FontWeight.Bold),
        titleMedium = titleMedium.at(17, 22, FontWeight.SemiBold),
        titleSmall = titleSmall.at(15, 20, FontWeight.SemiBold),
        bodyLarge = bodyLarge.at(17, 24, FontWeight.Normal),
        bodyMedium = bodyMedium.at(15, 21, FontWeight.Normal),
        bodySmall = bodySmall.at(13, 18, FontWeight.Normal),
        labelLarge = labelLarge.at(15, 20, FontWeight.Medium),
        labelMedium = labelMedium.at(13, 18, FontWeight.Medium),
        labelSmall = labelSmall.at(11, 14, FontWeight.Medium),
    )
}

/** Glass bars, menus and sheets; wallpaper colors on Android 12+, dark as the viewer or the system says. */
@Composable
fun MeridianTheme(
    dark: Boolean = when (LocalContext.current.container.look.theme) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    },
    content: @Composable () -> Unit,
) {
    val look = LocalContext.current.container.look
    val colors = when {
        look.dynamicColor && AppLook.hasDynamicColor -> dynamicMochiColorScheme(dark)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    // Light or dark with the page and faintly in its colour: left to itself, glass over dark posters
    // turns dark on a light page, and its icons drown in busy artwork.
    val glass = remember(colors) {
        mochiGlassMaterials(MochiGlass(tint = colors.surface.copy(alpha = 0.4f), adaptive = false))
    }
    MochiTheme(colors = colors, textStyles = Type, materials = glass, content = content)
}
