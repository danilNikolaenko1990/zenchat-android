package de.danil.zenchat.core

import kotlin.math.pow
import kotlin.math.roundToInt

/** Chat wallpaper: a soft four-color gradient (corners) over [base], with a doodle pattern drawn in [stroke]. */
data class WallpaperSpec(
    /** Top left, top right, bottom right, bottom left (#rrggbb). */
    val colors: List<String>,
    val base: String,
    /** ARGB of the doodles. */
    val stroke: Long,
    val tile: Int = 200,
    /** A veil of the chat background over it (muted colors), ARGB or 0. */
    val veil: Long = 0,
)

/** Colors of one variant (light or dark) of a theme (#rrggbb). */
data class Palette(
    val bg: String, // chat area, dialogs
    val side: String, // chat list
    val line: String, // borders
    val text: String,
    val muted: String, // secondary text
    val accent: String, // names, links, badges
    val onAccent: String, // text on accent-colored badges and buttons
    val inBubble: String, // incoming bubble
    val out: String, // my bubble, selected chat
    val outRead: String, // my bubble once read
    val mention: String, // bubble that mentions me
    val error: String,
    /** Message area background, drawn under the bubbles; plain [bg] when null. */
    val wallpaper: WallpaperSpec? = null,
)

data class Theme(val id: String, val name: String, val source: String, val light: Palette, val dark: Palette)

private fun p(
    bg: String, side: String, line: String, text: String, muted: String, accent: String, onAccent: String,
    inn: String, out: String, outRead: String, mention: String, error: String,
) = Palette(bg, side, line, text, muted, accent, onAccent, inn, out, outRead, mention, error)

const val DEFAULT_THEME = "zen"

private val telegramDay = WallpaperSpec(listOf("#dbddbb", "#8dbf8f", "#d5d88d", "#88b884"), "#b5cf9e", 0x2928461EL)
private val telegramNight = WallpaperSpec(listOf("#1c3a3a", "#182f47", "#2a3520", "#1e3328"), "#0e1621", 0x0FFFFFFFL)

val THEMES: List<Theme> = listOf(
    Theme("zen", "ZenChat", "по умолчанию",
        p("#ffffff", "#f4f5f7", "#e2e4e8", "#1d1f23", "#6b7280", "#4a6fa5", "#ffffff", "#eef0f3", "#dbe6f6", "#bccfec", "#fbe9c8", "#c0392b"),
        p("#1b1d21", "#22252a", "#33373e", "#e6e8eb", "#9aa1ab", "#7ea2d8", "#ffffff", "#2a2e34", "#2c3d57", "#1f2d42", "#5a4720", "#ff7b6b")),
    Theme("telegram", "Telegram", "Telegram Day / Night",
        p("#e7ebf0", "#ffffff", "#dfe1e5", "#000000", "#707579", "#2481cc", "#ffffff", "#ffffff", "#eeffde", "#dcf5c4", "#fff3c4", "#e53935").copy(wallpaper = telegramDay),
        p("#0e1621", "#17212b", "#0b131b", "#f5f5f5", "#708499", "#5288c1", "#ffffff", "#182533", "#2b5278", "#264a6e", "#3a3520", "#ec3942").copy(wallpaper = telegramNight)),
    Theme("github", "GitHub", "GitHub Light / Dark",
        p("#ffffff", "#f6f8fa", "#d0d7de", "#1f2328", "#656d76", "#0969da", "#ffffff", "#eaeef2", "#ddf4ff", "#b6e3ff", "#fff8c5", "#cf222e"),
        p("#0d1117", "#161b22", "#30363d", "#e6edf3", "#8d96a0", "#4493f8", "#ffffff", "#21262d", "#12305e", "#0b2147", "#3d3010", "#f85149")),
    Theme("xcode", "Xcode", "Xcode Default Light / Dark",
        p("#ffffff", "#f5f5f7", "#dcdce0", "#1d1d1f", "#6e6e73", "#0b63ce", "#ffffff", "#ebebef", "#dcebff", "#bdd8fb", "#fff0c2", "#c41a16"),
        p("#292a30", "#1f2024", "#3a3b42", "#dfdfe0", "#8b95a1", "#0a84ff", "#ffffff", "#35363c", "#20384f", "#182a3d", "#4a3c1d", "#fc6a5d")),
    Theme("vscode", "Visual Studio Code", "Light+ / Dark Modern",
        p("#ffffff", "#f3f3f3", "#e0e0e0", "#1f1f1f", "#6e6e6e", "#005fb8", "#ffffff", "#e8e8e8", "#dcebf8", "#add6ff", "#fff4c4", "#e51400"),
        p("#1f1f1f", "#181818", "#2b2b2b", "#cccccc", "#9d9d9d", "#3794ff", "#ffffff", "#2a2d2e", "#04395e", "#062f4a", "#4b3c13", "#f85149")),
    Theme("one", "One", "Atom One Light / One Dark",
        p("#fafafa", "#f0f0f1", "#dbdbdc", "#383a42", "#6f7079", "#4078f2", "#ffffff", "#e5e5e6", "#e3ebfd", "#c8d7fb", "#fbefd5", "#e45649"),
        p("#282c34", "#21252b", "#3a3f4b", "#abb2bf", "#7f848e", "#61afef", "#1b1d23", "#2f343e", "#2c3b52", "#243146", "#4a3f26", "#e06c75")),
    Theme("nord", "Nord", "Snow Storm / Polar Night",
        p("#eceff4", "#e5e9f0", "#d8dee9", "#2e3440", "#4c566a", "#5e81ac", "#ffffff", "#dde3ec", "#d3e0ee", "#bfd0e4", "#f3e6c7", "#bf616a"),
        p("#2e3440", "#292e39", "#3b4252", "#eceff4", "#a0a8b7", "#88c0d0", "#2e3440", "#3b4252", "#3e4f66", "#354459", "#5a4f35", "#d57780")),
    Theme("solarized", "Solarized", "Solarized Light / Dark",
        p("#fdf6e3", "#eee8d5", "#ddd6c1", "#475b62", "#657b83", "#268bd2", "#ffffff", "#e8e1cc", "#d9e8ef", "#c0d9e8", "#f5e3b0", "#dc322f"),
        p("#002b36", "#00252e", "#0d3e4a", "#a0adad", "#7a939a", "#268bd2", "#ffffff", "#073642", "#083a55", "#072f45", "#3f3a12", "#e8504d")),
    Theme("gruvbox", "Gruvbox", "Gruvbox Light / Dark",
        p("#fbf1c7", "#f2e5bc", "#d5c4a1", "#3c3836", "#7c6f64", "#076678", "#ffffff", "#ebdbb2", "#dde5c9", "#c9d6ad", "#f7dc9c", "#9d0006"),
        p("#282828", "#1d2021", "#3c3836", "#ebdbb2", "#a89984", "#83a598", "#1d2021", "#3c3836", "#2d3b36", "#26332f", "#4f4020", "#fb4934")),
    Theme("catppuccin", "Catppuccin", "Latte / Mocha",
        p("#eff1f5", "#e6e9ef", "#ccd0da", "#4c4f69", "#6c6f85", "#1e66f5", "#ffffff", "#dce0e8", "#d7e0fb", "#bccdf8", "#f6e3c2", "#d20f39"),
        p("#1e1e2e", "#181825", "#313244", "#cdd6f4", "#a6adc8", "#89b4fa", "#1e1e2e", "#313244", "#2a3352", "#232b45", "#4a3f2e", "#f38ba8")),
    Theme("tokyonight", "Tokyo Night", "Tokyo Night Day / Night",
        p("#e1e2e7", "#d0d5e3", "#c4c8da", "#2a4a99", "#55649f", "#2e7de9", "#ffffff", "#c8ccdc", "#c6d4f0", "#adc3ec", "#ecdcb9", "#f52a65"),
        p("#1a1b26", "#16161e", "#292e42", "#c0caf5", "#8890b5", "#7aa2f7", "#1a1b26", "#24283b", "#283457", "#20294a", "#45402a", "#f7768e")),
    Theme("rosepine", "Rosé Pine", "Rosé Pine Dawn / Main",
        p("#faf4ed", "#fffaf3", "#dfdad9", "#575279", "#797593", "#286983", "#ffffff", "#f2e9e1", "#dfeaee", "#c7dde5", "#f6e1c6", "#b4637a"),
        p("#191724", "#1f1d2e", "#26233a", "#e0def4", "#908caa", "#c4a7e7", "#191724", "#26233a", "#312b4a", "#2a2540", "#4a3b2b", "#eb6f92")),
    Theme("everforest", "Everforest", "Everforest Light / Dark",
        p("#fdf6e3", "#f4f0d9", "#e0dcc7", "#4f5b62", "#6f7d6e", "#2f8f6a", "#ffffff", "#efebd4", "#e6efd8", "#d3e3bf", "#f8e8c0", "#f85552"),
        p("#2d353b", "#232a2e", "#3d484d", "#d3c6aa", "#9da9a0", "#a7c080", "#2d353b", "#343f44", "#425047", "#3a4640", "#4d4c43", "#e67e80")),
    Theme("ayu", "Ayu", "Ayu Light / Dark",
        p("#fcfcfc", "#f3f4f5", "#e4e6e8", "#5c6166", "#787f87", "#c96a12", "#ffffff", "#eef0f2", "#e1eefa", "#c8e0f7", "#fdecc8", "#e65050"),
        p("#0d1017", "#0b0e14", "#222733", "#bfbdb6", "#8a919e", "#e6b450", "#0d1017", "#161b24", "#1c2a3a", "#162232", "#3b3120", "#d95757")),
    Theme("kanagawa", "Kanagawa", "Kanagawa Lotus / Wave",
        p("#f2ecbc", "#e7dba0", "#d5cea3", "#545464", "#7a7972", "#4d699b", "#ffffff", "#e5ddb0", "#dfe1cf", "#c9d3c8", "#f0d6a8", "#c84053"),
        p("#1f1f28", "#16161d", "#2a2a37", "#dcd7ba", "#938f80", "#7e9cd8", "#1f1f28", "#2a2a37", "#223249", "#1b2738", "#49443c", "#ff5d62")),
    Theme("dracula", "Dracula", "Alucard / Dracula",
        p("#fffbeb", "#f2eedb", "#dedac6", "#1f1f1f", "#6c664b", "#644ac9", "#ffffff", "#eeead6", "#e8e2f6", "#d6cbf0", "#f6e7bf", "#cb3a2a"),
        p("#282a36", "#21222c", "#44475a", "#f8f8f2", "#8a95bd", "#bd93f9", "#282a36", "#343746", "#3b3355", "#322c49", "#4d4a2e", "#ff5555")),
)

fun themeById(id: String): Theme = THEMES.firstOrNull { it.id == id } ?: THEMES[0]

private fun rgb(hex: String) = hex.removePrefix("#").toInt(16)

/** Relative luminance (0 = black, 1 = white) of a #rrggbb color. */
fun luminance(hex: String): Double {
    val n = rgb(hex)
    fun ch(v: Int): Double {
        val c = v / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * ch((n shr 16) and 255) + 0.7152 * ch((n shr 8) and 255) + 0.0722 * ch(n and 255)
}

/** How light a variant looks overall: the chat area weighs more than the chat list. */
private fun lightness(pal: Palette) = (2 * luminance(pal.bg) + luminance(pal.side)) / 3

/** Themes from the lightest to the darkest, judged by the variant in use now. */
fun themesByLightness(dark: Boolean): List<Theme> =
    THEMES.sortedByDescending { lightness(if (dark) it.dark else it.light) }

/** Mixes two #rrggbb colors: t = 0 gives [a], t = 1 gives [b]. */
fun mix(a: String, b: String, t: Double): String {
    val x = rgb(a)
    val y = rgb(b)
    fun ch(shift: Int): Int {
        val u = (x shr shift) and 255
        val v = (y shr shift) and 255
        return (u + (v - u) * t).roundToInt()
    }
    return "#" + ((ch(16) shl 16) or (ch(8) shl 8) or ch(0)).toString(16).padStart(6, '0')
}

/** Black or white, whichever reads better on [bg]. */
fun readableOn(bg: String): String {
    val l = luminance(bg)
    return if ((l + 0.05) / 0.05 > 1.05 / (l + 0.05)) "#000000" else "#ffffff"
}

/**
 * Muted: text, accents and bubbles fade toward the background.
 * Contrast: text goes black / white, borders and secondary text get sharper, the background more extreme.
 */
fun adjustContrast(pal: Palette, contrast: Contrast, dark: Boolean): Palette {
    if (contrast == Contrast.Normal) return pal
    val adjusted = recolor(pal, contrast, dark)
    return adjusted.copy(onAccent = readableOn(adjusted.accent))
}

private fun recolor(pal: Palette, contrast: Contrast, dark: Boolean): Palette {
    val bg = pal.bg
    if (contrast == Contrast.Soft) {
        fun fade(c: String, t: Double) = mix(c, bg, t)
        return pal.copy(
            text = fade(pal.text, 0.15),
            muted = fade(pal.muted, 0.12),
            accent = fade(pal.accent, 0.15),
            line = fade(pal.line, 0.4),
            side = fade(pal.side, 0.3),
            inBubble = fade(pal.inBubble, 0.35),
            out = fade(pal.out, 0.4),
            outRead = fade(pal.outRead, 0.4),
            mention = fade(pal.mention, 0.4),
            error = fade(pal.error, 0.2),
            wallpaper = pal.wallpaper?.copy(veil = 0x80000000L or rgb(bg).toLong()),
        )
    }
    val far = if (dark) "#ffffff" else "#000000" // the text's direction
    val near = if (dark) "#000000" else "#ffffff" // the background's direction
    return pal.copy(
        bg = mix(bg, near, 0.5),
        side = mix(pal.side, near, 0.3),
        text = far,
        muted = mix(pal.muted, far, 0.45),
        accent = mix(pal.accent, far, if (dark) 0.2 else 0.3),
        line = mix(pal.line, far, 0.3),
        inBubble = mix(pal.inBubble, far, 0.06),
        out = mix(pal.out, pal.accent, 0.2),
        outRead = mix(pal.outRead, pal.accent, 0.25),
        mention = mix(pal.mention, "#d98e04", 0.2),
        error = mix(pal.error, far, 0.15),
    )
}

// --- Wallpapers (wallpapers.ts) ---

data class Wallpaper(val id: String, val name: String, val colors: List<String>, val tile: Int = 200)

val WALLPAPERS: List<Wallpaper> = listOf(
    Wallpaper("classic", "Классика", listOf("#dbddbb", "#6ba587", "#d5d88d", "#88b884")),
    Wallpaper("sky", "Небо", listOf("#a8d5ff", "#6fb1fc", "#c3e4ff", "#8bc4f5")),
    Wallpaper("lavender", "Лаванда", listOf("#d8c8f2", "#a48ee0", "#e6d9f7", "#b9a3e8"), 220),
    Wallpaper("peach", "Персик", listOf("#ffd8b8", "#f4a679", "#ffe6c9", "#f7bd94")),
    Wallpaper("sakura", "Сакура", listOf("#f9cfe0", "#e88fb5", "#fde3ee", "#f0a9c8"), 180),
    Wallpaper("sea", "Море", listOf("#a6e3e0", "#4fb3bf", "#c9efe9", "#6cc6c4")),
    Wallpaper("sunset", "Закат", listOf("#ffd194", "#f88f70", "#fbb3a1", "#ffc685"), 240),
    Wallpaper("forest", "Лес", listOf("#b7d7a8", "#5e9c6b", "#cfe3b4", "#7fb27a")),
    Wallpaper("sand", "Песок", listOf("#efe0c0", "#d1b27c", "#f6ead2", "#dcc394"), 220),
    Wallpaper("lemon", "Лимон", listOf("#f6f0a0", "#d8d860", "#fbf6c4", "#e6e27c")),
    Wallpaper("amethyst", "Аметист", listOf("#c9b6e4", "#8e6fc4", "#b5a0e0", "#d8a8d8"), 180),
    Wallpaper("turquoise", "Бирюза", listOf("#9ee6cf", "#3fbf9f", "#c4f0e0", "#69d0b4")),
    Wallpaper("caramel", "Карамель", listOf("#e8c39e", "#c08552", "#f0d5b5", "#d1a173"), 240),
    Wallpaper("graphite", "Графит", listOf("#d5d9de", "#9aa3ad", "#e4e7ea", "#b2b9c1")),
    Wallpaper("aurora", "Сияние", listOf("#a1f0c8", "#7aa7f5", "#c8a6f0", "#8fe0e6"), 220),
)

private const val NIGHT = "#0b0f14"

/** A wallpaper for the light or dark mode; null for an unknown id. */
fun wallpaperSpec(id: String, dark: Boolean): WallpaperSpec? {
    val w = WALLPAPERS.firstOrNull { it.id == id } ?: return null
    val a = w.colors[0]
    val c = w.colors[2]
    if (!dark) return WallpaperSpec(w.colors, mix(a, c, 0.5), 0x261E281EL, w.tile)
    return WallpaperSpec(w.colors.map { mix(it, NIGHT, 0.72) }, mix(NIGHT, a, 0.1), 0x12FFFFFFL, w.tile)
}

/** The chat wallpaper chosen in the settings: "theme" keeps the theme's own, "none" a plain background. */
fun withWallpaper(pal: Palette, wallpaper: String, dark: Boolean): Palette = when (wallpaper) {
    "theme" -> pal
    "none" -> pal.copy(wallpaper = null)
    else -> pal.copy(wallpaper = wallpaperSpec(wallpaper, dark) ?: pal.wallpaper)
}

/** The palette in use: theme, its light / dark variant, wallpaper and contrast. */
fun currentPalette(s: Settings, dark: Boolean): Palette {
    val theme = themeById(s.theme)
    return adjustContrast(withWallpaper(if (dark) theme.dark else theme.light, s.wallpaper, dark), s.contrast, dark)
}
