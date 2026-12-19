package de.danil.zenchat.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.danil.zenchat.ZenChatApp
import de.danil.zenchat.core.Contrast
import de.danil.zenchat.core.Palette
import de.danil.zenchat.core.Settings
import de.danil.zenchat.core.WallpaperSpec
import de.danil.zenchat.core.currentPalette

fun hex(s: String): Color = Color(0xFF000000 or s.removePrefix("#").toLong(16))

/** The palette as Compose colors (the CSS variables of the desktop app). */
@Immutable
data class ZenColors(
    val bg: Color,
    val side: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val inBubble: Color,
    val out: Color,
    val outRead: Color,
    val mention: Color,
    val error: Color,
    val wallpaper: WallpaperSpec?,
    val dark: Boolean,
    val contrast: Contrast,
) {
    companion object {
        fun of(p: Palette, dark: Boolean, contrast: Contrast) = ZenColors(
            hex(p.bg), hex(p.side), hex(p.line), hex(p.text), hex(p.muted), hex(p.accent), hex(p.onAccent),
            hex(p.inBubble), hex(p.out), hex(p.outRead), hex(p.mention), hex(p.error), p.wallpaper, dark, contrast,
        )
    }
}

/** Telegram's orange for mentions (badge, button). */
val MentionOrange = Color(0xFFD98E04)
val OnlineGreen = Color(0xFF2FB344)

val LocalZen = staticCompositionLocalOf<ZenColors> { error("no theme") }
val LocalSettings = staticCompositionLocalOf { Settings() }

val zen: ZenColors @Composable get() = LocalZen.current

/** The chosen theme in its light or dark variant (following the system), contrast and text scale. */
@Composable
fun ZenTheme(content: @Composable () -> Unit) {
    val settings by ZenChatApp.instance.settings.state.collectAsStateWithLifecycle()
    val dark = isSystemInDarkTheme()
    val colors = remember(settings.theme, settings.contrast, settings.wallpaper, dark) {
        ZenColors.of(currentPalette(settings, dark), dark, settings.contrast)
    }
    val scheme = if (dark) {
        darkColorScheme(
            primary = colors.accent, onPrimary = colors.onAccent, background = colors.bg, onBackground = colors.text,
            surface = colors.bg, onSurface = colors.text, surfaceVariant = colors.inBubble, onSurfaceVariant = colors.muted,
            surfaceContainer = colors.side, surfaceContainerHigh = colors.side, surfaceContainerLow = colors.bg,
            surfaceContainerHighest = colors.inBubble, outline = colors.line, outlineVariant = colors.line,
            error = colors.error, secondaryContainer = colors.out, onSecondaryContainer = colors.text,
        )
    } else {
        lightColorScheme(
            primary = colors.accent, onPrimary = colors.onAccent, background = colors.bg, onBackground = colors.text,
            surface = colors.bg, onSurface = colors.text, surfaceVariant = colors.inBubble, onSurfaceVariant = colors.muted,
            surfaceContainer = colors.side, surfaceContainerHigh = colors.side, surfaceContainerLow = colors.bg,
            surfaceContainerHighest = colors.inBubble, outline = colors.line, outlineVariant = colors.line,
            error = colors.error, secondaryContainer = colors.out, onSecondaryContainer = colors.text,
        )
    }
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalZen provides colors,
        LocalSettings provides settings,
        LocalDensity provides Density(density.density, density.fontScale * settings.zoom),
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
