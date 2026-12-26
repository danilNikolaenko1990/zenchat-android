package de.danil.zenchat.ui

import android.content.Intent
import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil3.compose.AsyncImage
import de.danil.zenchat.core.durationText
import de.danil.zenchat.core.YouTubeVideo
import de.danil.zenchat.td.YouTube
import de.danil.zenchat.td.download
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.zip.GZIPInputStream

/** Fits width × height into a square box of [max], keeping proportions. */
fun fitBox(width: Int, height: Int, max: Dp): DpSize {
    if (width <= 0 || height <= 0) return DpSize(max, max)
    val k = minOf(max.value / width, max.value / height, 1f)
    return DpSize((width * k).dp, (height * k).dp)
}

/** Whether the element is on screen now (for animations: they play only then). */
@Composable
fun Modifier.trackVisible(onChange: (Boolean) -> Unit): Modifier =
    onGloballyPositioned { val b = it.boundsInWindow(); onChange(b.height > 0f && b.width > 0f) }

/** A bubble shows at most ~260 dp, so ~800 px (Telegram's "x" size) is plenty; the full size is loaded in the viewer. */
fun mediumSize(sizes: List<TdApi.PhotoSize>) = sizes.firstOrNull { maxOf(it.width, it.height) >= 720 } ?: sizes.lastOrNull()

/**
 * Photo in a bubble: a medium size (the full one opens on tap), muted where photos are muted. In an album it is
 * cropped to its [tile] of the grid, and [onOpen] (given the file shown here) opens the whole album.
 */
@Composable
fun PhotoView(
    sizes: List<TdApi.PhotoSize>, muted: Boolean, max: Dp = 260.dp, tile: DpSize? = null,
    onOpen: (String?) -> Unit = { Overlays.photo = PhotoRequest(listOf(sizes), 0, it, muted) },
) {
    val preferred = mediumSize(sizes)
    // If a file can't be shown, step down to smaller sizes.
    val failed = remember { mutableStateListOf<Int>() }
    val size = if (failed.isEmpty()) preferred else sizes.reversed().firstOrNull { it.photo.id !in failed }
    val box = tile ?: fitBox(preferred?.width ?: 0, preferred?.height ?: 0, max)
    val path = rememberLocalPath(size?.photo)
    val dark = zen.dark
    Box(
        Modifier.size(box).clip(RoundedCornerShape(if (tile == null) 10.dp else 4.dp)).background(zen.muted.copy(alpha = 0.12f))
            .clickable(enabled = path != null) { onOpen(path) },
        contentAlignment = Alignment.Center,
    ) {
        if (path != null) {
            AsyncImage(
                model = File(path),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = if (muted) mutedMediaFilter(dark) else null,
                modifier = Modifier.size(box),
                onError = { size?.let { failed += it.photo.id } },
            )
        } else Text("фото…", color = zen.muted, fontSize = 13.sp)
    }
}

/** Animated .tgs sticker: gzipped Lottie JSON. */
@Composable
private fun LottieSticker(path: String, box: DpSize, play: Boolean, onError: () -> Unit) {
    val json by produceState<String?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching { GZIPInputStream(File(path).inputStream()).bufferedReader().use { it.readText() } }.getOrNull()
        }
        if (value == null) onError()
    }
    val composition by rememberLottieComposition(LottieCompositionSpec.JsonString(json ?: "{}"))
    if (json != null && composition != null) {
        LottieAnimation(composition, modifier = Modifier.size(box), iterations = LottieConstants.IterateForever, isPlaying = play)
    }
}

/**
 * Sticker: WebP image, WebM video (shown by its still preview) or TGS (Lottie). Animated ones play only while on
 * screen, and with "Не воспроизводить анимацию" (or [still], used in grids) only after a tap.
 */
@Composable
fun StickerView(sticker: TdApi.Sticker, size: Dp = 150.dp, still: Boolean = false, onClick: (() -> Unit)? = null, onLongClick: (() -> Unit)? = null) {
    val gifStill = LocalSettings.current.gifStill
    val isStill = still || gifStill
    val box = fitBox(sticker.width, sticker.height, size)
    var visible by remember { mutableStateOf(false) }
    var tapped by remember { mutableStateOf(false) }
    val format = sticker.format
    val lottie = format is TdApi.StickerFormatTgs
    val wantFile = format is TdApi.StickerFormatWebp || (lottie && (!isStill || tapped))
    val path = rememberLocalPath(sticker.sticker, wantFile, if (isStill) 16 else 1)
    val thumb = rememberLocalPath(sticker.thumbnail?.file, true, if (isStill) 8 else 1)
    var failed by remember(sticker.sticker.id) { mutableStateOf(false) }
    val play = visible && (!isStill || tapped)
    Box(
        Modifier.size(box).trackVisible { visible = it }
            .then(
                if (onClick != null || (isStill && lottie)) Modifier.combinedClickableCompat(
                    onClick = { if (isStill && lottie && !tapped && onClick == null) tapped = true else onClick?.invoke() },
                    onLongClick = onLongClick,
                ) else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            path != null && !failed && format is TdApi.StickerFormatWebp ->
                AsyncImage(File(path), sticker.emoji, Modifier.size(box), onError = { failed = true })
            path != null && !failed && lottie && wantFile -> LottieSticker(path, box, play) { failed = true }
            thumb != null -> AsyncImage(File(thumb), sticker.emoji, Modifier.size(box))
            else -> Text(sticker.emoji ?: "…", fontSize = (size.value * 0.3f).sp)
        }
    }
}

/** A looping silent video that plays only while [play] (GIFs). */
@Composable
fun LoopVideo(path: String, box: DpSize, play: Boolean, muted: Boolean = true, loop: Boolean = true) {
    val context = LocalContext.current
    val player = remember(path) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
            repeatMode = if (loop) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
            volume = if (muted) 0f else 1f
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, play) { player.playWhenReady = play }
    AndroidView(
        factory = { TextureView(it).also { v -> player.setVideoTextureView(v) } },
        modifier = Modifier.size(box),
    )
}

/**
 * GIF (Telegram sends them as silent MP4). Downloads once composed (near the screen), plays only while visible.
 * [still]: just the preview until tapped (pickers, "Не воспроизводить анимацию").
 */
@Composable
fun AnimationView(animation: TdApi.Animation, max: Dp = 240.dp, still: Boolean = false, onClick: (() -> Unit)? = null) {
    val isStill = still || LocalSettings.current.gifStill
    val box = fitBox(animation.width, animation.height, max)
    var visible by remember { mutableStateOf(false) }
    var tapped by remember { mutableStateOf(false) }
    val wantVideo = !isStill || tapped
    val path = rememberLocalPath(animation.animation, wantVideo, if (isStill) 32 else 1)
    val thumbIsVideo = animation.thumbnail?.format is TdApi.ThumbnailFormatMpeg4
    val thumb = rememberLocalPath(if (thumbIsVideo) null else animation.thumbnail?.file, true, if (isStill) 16 else 1)
    Box(
        Modifier.size(box).clip(RoundedCornerShape(10.dp)).background(zen.muted.copy(alpha = 0.12f))
            .trackVisible { visible = it }
            .clickable { if (onClick != null) onClick() else if (isStill) tapped = !tapped },
        contentAlignment = Alignment.Center,
    ) {
        when {
            path != null && wantVideo -> LoopVideo(path, box, visible)
            thumb != null -> AsyncImage(File(thumb), "GIF", Modifier.size(box), contentScale = ContentScale.Crop)
            else -> Text("GIF…", color = zen.muted, fontSize = 13.sp)
        }
        if (isStill && !tapped && onClick == null) MediaLabel("GIF ▶", Modifier.align(Alignment.BottomStart))
    }
}

@Composable
fun MediaLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text, color = Color.White, fontSize = 12.sp,
        modifier = modifier.padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

private fun duration(sec: Int) = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"

/**
 * A video in a bubble: its preview with ▶ and the length; a tap downloads it (Telegram videos can be large, so never
 * before) and plays it full screen with the usual controls.
 */
@Composable
fun VideoView(video: TdApi.Video, muted: Boolean, max: Dp = 260.dp, tile: DpSize? = null) {
    val box = tile ?: fitBox(if (video.width > 0) video.width else 16, if (video.height > 0) video.height else 9, max)
    val thumbIsVideo = video.thumbnail?.format is TdApi.ThumbnailFormatMpeg4
    val thumb = rememberLocalPath(if (thumbIsVideo) null else video.thumbnail?.file)
    val dark = zen.dark
    Box(
        Modifier.size(box).clip(RoundedCornerShape(if (tile == null) 10.dp else 4.dp)).background(Color(0xFF202020))
            .clickable { Overlays.video = VideoRequest(video, muted) },
        contentAlignment = Alignment.Center,
    ) {
        if (thumb != null) AsyncImage(
            File(thumb), null, Modifier.size(box), contentScale = ContentScale.Crop,
            colorFilter = if (muted) mutedMediaFilter(dark) else null,
        )
        Box(Modifier.size(48.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
            Text("▶", color = Color.White, fontSize = 20.sp)
        }
        if (video.duration > 0) MediaLabel(duration(video.duration), Modifier.align(Alignment.BottomEnd))
    }
}

/** The preview, or ([hidden]: chosen in the settings for this person or chat) a button that shows it. */
@Composable
fun YouTubePreview(video: YouTubeVideo, hidden: Boolean, muted: Boolean) {
    var asked by rememberSaveable(video.url) { mutableStateOf(false) }
    if (!hidden || asked) return YouTubeCard(video, muted, asked = hidden)
    Text(
        "▶ Показать превью", color = zen.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).background(zen.accent.copy(alpha = 0.08f))
            .clickable {
                video.id?.let(YouTube::retry)
                asked = true
            }.padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/**
 * A YouTube link as a video card: thumbnail with ▶ and duration, title and channel. A tap opens the video in the
 * YouTube app (or the browser). What Telegram's preview lacks — or all of it, when there is none — comes from YouTube.
 */
@Composable
private fun YouTubeCard(video: YouTubeVideo, muted: Boolean, asked: Boolean, max: Dp = 260.dp) {
    val context = LocalContext.current
    val id = video.id
    val file = (video.sizes.firstOrNull { maxOf(it.width, it.height) >= 480 } ?: video.sizes.lastOrNull())?.photo
    var picture by remember(video.url, file?.id) { mutableStateOf<String?>(null) }
    var missing by remember(video.url, file?.id) { mutableStateOf(file == null && (id == null || YouTube.failedLately(id))) }
    LaunchedEffect(video.url, file?.id) {
        picture = store.download(file) ?: id?.let { YouTube.thumbnail(context, it) }
        missing = picture == null
    }
    val info by produceState<YouTube.Info?>(null, id) {
        if (id != null && video.title.isEmpty()) value = YouTube.info(context, id)
    }
    val title = video.title.ifEmpty { info?.title.orEmpty() }
    val author = video.author.ifEmpty { info?.author.orEmpty() }
    if (missing && title.isEmpty()) {
        // No such video, or no connection to YouTube: the link in the text is enough, unless a tap asked for more.
        if (asked) Text("Превью недоступно", color = zen.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        return
    }
    val dark = zen.dark
    Column(
        Modifier.padding(top = 6.dp).width(max).clip(RoundedCornerShape(10.dp))
            .background(zen.accent.copy(alpha = 0.08f))
            .clickable {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(video.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            },
    ) {
        if (!missing) {
            val box = DpSize(max, max * 9f / 16f)
            Box(Modifier.size(box).background(Color.Black), contentAlignment = Alignment.Center) {
                picture?.let {
                    AsyncImage(
                        File(it), null, Modifier.size(box), contentScale = ContentScale.Crop,
                        colorFilter = if (muted) mutedMediaFilter(dark) else null, onError = { missing = true },
                    )
                }
                Box(
                    Modifier.size(54.dp, 38.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xE6FF0000)),
                    contentAlignment = Alignment.Center,
                ) { Text("▶", color = Color.White, fontSize = 20.sp) }
                if (video.duration > 0) Text(
                    durationText(video.duration), color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .clip(RoundedCornerShape(4.dp)).background(Color(0xB3000000)).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                "▶ YouTube", color = Color(0xFFE53935), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            )
            if (title.isNotEmpty()) Text(title, color = zen.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (author.isNotEmpty()) Text(author, color = zen.muted, fontSize = 13.sp, maxLines = 1)
        }
    }
}
