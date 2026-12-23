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
import androidx.core.content.edit
import app.meridian.client.container
import ui.feice.mochi.theme.MochiGlass
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.darkColorScheme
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
    MochiTheme(colors = colors, materials = glass, content = content)
}
