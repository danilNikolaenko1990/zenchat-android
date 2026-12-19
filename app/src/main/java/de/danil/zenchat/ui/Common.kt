package de.danil.zenchat.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import de.danil.zenchat.ZenChatApp
import de.danil.zenchat.core.Contrast
import de.danil.zenchat.core.ReadStatus
import de.danil.zenchat.core.WallpaperSpec
import de.danil.zenchat.td.download
import kotlinx.coroutines.delay
import org.drinkless.tdlib.TdApi
import java.io.File
import kotlin.math.hypot

val app get() = ZenChatApp.instance
val store get() = ZenChatApp.instance.store

/** Downloads a TDLib file (if [enabled]) and gives its local path, or null while loading. */
@Composable
fun rememberLocalPath(file: TdApi.File?, enabled: Boolean = true, priority: Int = 1): String? {
    val path by produceState<String?>(null, file?.id, enabled) {
        value = null
        if (file == null || !enabled) return@produceState
        value = store.download(file, priority)
    }
    return path
}

/** Re-composes every [ms] so "online" runs out and "5 минут назад" moves on without a TDLib update. */
@Composable
fun rememberNow(ms: Long): Long {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ms) {
        while (true) {
            delay(ms)
            now = System.currentTimeMillis()
        }
    }
    return now
}

// --- Muted colors (the CSS filters of the desktop app) ---

/** grayscale(g) contrast(c) brightness(b), like the CSS filters. */
fun filterMatrix(gray: Float, contrast: Float, brightness: Float, saturate: Float = 1f): ColorMatrix {
    val m = ColorMatrix().apply { setToSaturation((1 - gray) * saturate) }
    val t = (1 - contrast) * 0.5f * 255f
    val c = ColorMatrix(
        floatArrayOf(
            contrast, 0f, 0f, 0f, t,
            0f, contrast, 0f, 0f, t,
            0f, 0f, contrast, 0f, t,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    val b = ColorMatrix().apply { setToScale(brightness, brightness, brightness, 1f) }
    m.timesAssign(c)
    m.timesAssign(b)
    return m
}

/** Muted photos: grayscale(.8) contrast(.92) and a little lighter (darker at night). */
fun mutedMediaFilter(dark: Boolean) = ColorFilter.colorMatrix(filterMatrix(0.8f, 0.92f, if (dark) 0.85f else 1.03f))

private class AvatarLook(val filter: ColorFilter?, val alpha: Float)

private fun avatarLook(bright: Boolean, contrast: Contrast, dark: Boolean): AvatarLook = when {
    contrast == Contrast.Soft -> AvatarLook(ColorFilter.colorMatrix(filterMatrix(0.9f, 0.8f, 1f)), 0.6f)
    contrast == Contrast.High && bright -> AvatarLook(ColorFilter.colorMatrix(filterMatrix(0f, 1.12f, 1f, 1.15f)), 1f)
    contrast == Contrast.High -> AvatarLook(ColorFilter.colorMatrix(filterMatrix(0.35f, 1.1f, 1f)), 1f)
    bright -> AvatarLook(null, 1f)
    else -> AvatarLook(ColorFilter.colorMatrix(filterMatrix(0.75f, 0.9f, if (dark) 0.85f else 1.04f)), 0.8f)
}

private fun initials(title: String) =
    title.split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
        .joinToString("") { w -> String(Character.toChars(w.codePointAt(0))).uppercase() }.ifEmpty { "?" }

private fun hsl(h: Float, s: Float, l: Float): Color {
    val c = (1 - kotlin.math.abs(2 * l - 1)) * s
    val x = c * (1 - kotlin.math.abs((h / 60f) % 2 - 1))
    val m = l - c / 2
    val (r, g, b) = when {
        h < 60 -> Triple(c, x, 0f)
        h < 120 -> Triple(x, c, 0f)
        h < 180 -> Triple(0f, c, x)
        h < 240 -> Triple(0f, x, c)
        h < 300 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(r + m, g + m, b + m)
}

/**
 * Round avatar: the photo, or initials on a colored circle. Muted (desaturated, softer) by default to keep the
 * app calm; "Не приглушать цвет аватарок" in the settings turns that off. A green dot while the person is online.
 */
@Composable
fun Avatar(id: Long, title: String, file: TdApi.File?, size: Dp = 48.dp, online: Boolean = false, vivid: Boolean = false, ring: Color = zen.side) {
    val s = LocalSettings.current
    val look = avatarLook(s.brightAvatars || vivid, if (vivid) Contrast.Normal else s.contrast, zen.dark)
    val path = rememberLocalPath(file)
    Box(Modifier.size(size)) {
        if (path != null) {
            AsyncImage(
                model = File(path),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = look.filter,
                modifier = Modifier.size(size).clip(CircleShape).alpha(look.alpha),
            )
        } else {
            val h = ((kotlin.math.abs(id) * 47) % 360).toFloat()
            val bg = if (s.brightAvatars || vivid) hsl(h, 0.55f, 0.55f) else hsl(h, 0.18f, 0.62f)
            Box(
                Modifier.size(size).clip(CircleShape).alpha(look.alpha).background(bg),
                contentAlignment = Alignment.Center,
            ) {
                Text(initials(title), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.4f).sp)
            }
        }
        if (online) {
            Box(
                Modifier.align(Alignment.BottomEnd).size(size * 0.27f).clip(CircleShape)
                    .background(OnlineGreen).border(2.dp, ring, CircleShape),
            )
        }
    }
}

/** Someone is typing: Telegram-like jumping dots, with who (in groups) or what (a voice note, a photo…) next to them. */
@Composable
fun TypingIndicator(text: String, color: Color = zen.accent) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (text.isNotEmpty()) {
            Text(text, color = color, fontSize = 13.sp, maxLines = 1)
            Spacer(Modifier.width(4.dp))
        }
        val t = rememberInfiniteTransition(label = "typing")
        repeat(3) { i ->
            val y by t.animateFloat(
                initialValue = 1f, targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    keyframes {
                        durationMillis = 1200
                        1f at 0 + i * 150 using FastOutSlowInEasing
                        -3f at 360 + i * 150 using FastOutSlowInEasing
                        1f at 720 + i * 150
                    },
                    RepeatMode.Restart,
                ),
                label = "dot$i",
            )
            Box(
                Modifier.padding(horizontal = 1.5.dp).size(5.dp)
                    .drawBehind { drawCircle(color.copy(alpha = if (y < 0) 1f else 0.4f), center = Offset(size.width / 2, size.height / 2 + y.dp.toPx())) },
            )
        }
    }
}

/** Telegram-style ticks: one check when sent, two overlapping checks when read; a clock or ⚠ otherwise. */
@Composable
fun TickIcon(status: ReadStatus, color: Color) {
    when (status) {
        ReadStatus.Pending -> Text("🕓", fontSize = 11.sp)
        ReadStatus.Failed -> Text("⚠", fontSize = 12.sp, color = zen.error)
        else -> Canvas(Modifier.size(18.dp, 12.dp)) {
            val k = size.width / 18f
            val stroke = Stroke(width = 1.6f * k, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val p = Path().apply { moveTo(1.5f * k, 6.5f * k); lineTo(4.8f * k, 9.8f * k); lineTo(11.5f * k, 2.5f * k) }
            drawPath(p, color, style = stroke)
            if (status == ReadStatus.Read) {
                val q = Path().apply { moveTo(7.6f * k, 9.2f * k); lineTo(8.2f * k, 9.8f * k); lineTo(14.9f * k, 2.5f * k) }
                drawPath(q, color, style = stroke)
            }
        }
    }
}

@Composable
fun CountBadge(text: String, bg: Color, fg: Color = Color.White) {
    Box(
        Modifier.clip(CircleShape).background(bg).padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

// --- Wallpaper: soft four-color gradient with our own doodle pattern over it (wallpapers.ts) ---

private val doodles: List<Path> by lazy {
    val parser = PathParser()
    fun path(d: String, dx: Float, dy: Float, rot: Float = 0f): Path {
        val p = parser.parsePathString(d).toPath()
        val m = androidx.compose.ui.graphics.Matrix().apply {
            translate(dx, dy)
            if (rot != 0f) rotateZ(rot)
        }
        p.transform(m)
        return p
    }
    fun circle(cx: Float, cy: Float, r: Float) =
        path("M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z", 0f, 0f)
    listOf(
        path("M4 0h24a4 4 0 0 1 4 4v14a4 4 0 0 1-4 4H12l-6 6v-6H4a4 4 0 0 1-4-4V4a4 4 0 0 1 4-4z", 18f, 16f),
        path("M0 10 30 0 20 28 14 16zM14 16 30 0", 118f, 24f, -12f),
        path("M10 0l3 7 7 .6-5.4 4.6 1.7 7.3L10 15.6 3.7 19.5 5.4 12.2 0 7.6 7 7z", 72f, 84f),
        path("M10 18S0 11 0 5a5 5 0 0 1 10-1 5 5 0 0 1 10 1c0 6-10 13-10 13z", 158f, 104f, 10f),
        path("M6 20V2l12-2v16", 22f, 124f),
        circle(22f + 3f, 124f + 20f, 3f),
        circle(22f + 15f, 124f + 16f, 3f),
        path("M6 16h20a6 6 0 0 0 0-12 8 8 0 0 0-15-1A6 6 0 0 0 6 16z", 104f, 156f),
        circle(170f, 44f, 10f),
        path("M-5 3a6 6 0 0 0 10 0", 170f, 44f),
        circle(166.5f, 41f, 0.6f),
        circle(173.5f, 41f, 0.6f),
        path("M3 0h20a3 3 0 0 1 3 3v12a3 3 0 0 1-3 3H3a3 3 0 0 1-3-3V3a3 3 0 0 1 3-3z", 56f, 150f, -8f),
        path("m1 2 12 9 12-9", 56f, 150f, -8f),
        path("M14 0a12 12 0 1 0 8 20A10 10 0 0 1 14 0z", 64f, 30f),
        path("M0 8h16M8 0v16", 150f, 166f),
        circle(110f, 100f, 3f), circle(40f, 80f, 2f), circle(185f, 140f, 2.5f), circle(95f, 60f, 1.8f), circle(12f, 185f, 2f),
    )
}

/** Draws the chat wallpaper (or the plain background) behind the content. */
fun Modifier.wallpaper(spec: WallpaperSpec?, bg: Color): Modifier = drawBehind {
    if (spec == null) {
        drawRect(bg)
        return@drawBehind
    }
    drawRect(hex(spec.base))
    val far = { x: Float, y: Float ->
        maxOf(hypot(x, y), hypot(size.width - x, y), hypot(x, size.height - y), hypot(size.width - x, size.height - y))
    }
    val spots = listOf(
        Triple(0.12f to 0.18f, spec.colors[0], 0.55f),
        Triple(0.88f to 0.12f, spec.colors[1], 0.50f),
        Triple(0.80f to 0.90f, spec.colors[2], 0.55f),
        Triple(0.15f to 0.85f, spec.colors[3], 0.55f),
    )
    for ((pos, color, reach) in spots.reversed()) {
        val c = Offset(size.width * pos.first, size.height * pos.second)
        val r = far(c.x, c.y) * reach
        val col = hex(color)
        drawRect(Brush.radialGradient(listOf(col, col.copy(alpha = 0f)), center = c, radius = r.coerceAtLeast(1f)))
    }
    val tile = spec.tile.dp.toPx()
    val k = tile / spec.tile
    val strokeColor = Color(spec.stroke.toInt())
    var y = 0f
    while (y < size.height) {
        var x = 0f
        while (x < size.width) {
            translate(x, y) {
                withTransform({ scale(k, k, Offset.Zero) }) {
                    for (p in doodles) drawPath(p, strokeColor, style = Stroke(width = 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            x += tile
        }
        y += tile
    }
    if (spec.veil != 0L) drawRect(Color(spec.veil.toInt()))
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLongClick: (() -> Unit)? = null, onDoubleClick: (() -> Unit)? = null) =
    combinedClickable(onClick = onClick, onLongClick = onLongClick, onDoubleClick = onDoubleClick)

/** A rounded chip-like background. */
fun Modifier.chip(bg: Color, radius: Dp = 12.dp) = clip(androidx.compose.foundation.shape.RoundedCornerShape(radius)).background(bg)
