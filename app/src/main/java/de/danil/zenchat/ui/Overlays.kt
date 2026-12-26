package de.danil.zenchat.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import org.drinkless.tdlib.TdApi
import java.io.File

/** One photo or an album's: opened at [start], of which [preview] is already on the phone. */
class PhotoRequest(val photos: List<List<TdApi.PhotoSize>>, val start: Int, val preview: String?, val muted: Boolean)
class VideoRequest(val video: TdApi.Video, val muted: Boolean)

/** Full-screen things over the whole app: the photo viewer and the video player. */
object Overlays {
    var photo by mutableStateOf<PhotoRequest?>(null)
    var video by mutableStateOf<VideoRequest?>(null)
}

@Composable
fun OverlayHost() {
    Overlays.photo?.let { PhotoViewer(it) { Overlays.photo = null } }
    Overlays.video?.let { VideoPlayer(it) { Overlays.video = null } }
}

/**
 * Full-size photo: the largest size Telegram has, fit to the screen. Pinch to zoom, drag to move a zoomed photo,
 * double tap zooms in / back; a swipe goes through the album. Muted photos stay muted here too, color only on request.
 */
@Composable
private fun PhotoViewer(req: PhotoRequest, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val pager = rememberPagerState(req.start) { req.photos.size }
    val zoom = remember { ZoomState() }
    var color by remember { mutableStateOf(!req.muted) }
    LaunchedEffect(pager.currentPage) { zoom.reset() }
    Box(Modifier.fillMaxSize().background(Color(0xF0000000))) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = zoom.scale == 1f) { page ->
            PhotoPage(
                req.photos[page], if (page == req.start) req.preview else null, color,
                if (page == pager.currentPage) zoom else null, onClose,
            )
        }
        if (req.photos.size > 1) Text(
            "${pager.currentPage + 1} из ${req.photos.size}", color = Color.White,
            modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(16.dp),
        )
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            if (req.muted) TextButton(onClick = { color = !color }) { Text(if (color) "Приглушить" else "В цвете", color = Color.White) }
            if (zoom.scale != 1f) TextButton(onClick = zoom::reset) { Text("100%", color = Color.White) }
            TextButton(onClick = onClose) { Text("✕ Закрыть", color = Color.White) }
        }
    }
}

private class ZoomState {
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }
}

/** [zoom] is null for the neighbors of the page being looked at. */
@Composable
private fun PhotoPage(sizes: List<TdApi.PhotoSize>, preview: String?, color: Boolean, zoom: ZoomState?, onClose: () -> Unit) {
    val full = rememberLocalPath(sizes.lastOrNull()?.photo, true, 32)
    val medium = rememberLocalPath(mediumSize(sizes)?.photo, preview == null, 32)
    val src = full ?: preview ?: medium
    Box(
        Modifier.fillMaxSize()
            .pointerInput(zoom) {
                if (zoom == null) return@pointerInput
                // One finger on a photo that isn't zoomed is left to the pager.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (zoom.scale > 1f || event.changes.count { it.pressed } > 1) {
                            zoom.scale = (zoom.scale * event.calculateZoom()).coerceIn(1f, 8f)
                            zoom.offset = if (zoom.scale <= 1f) Offset.Zero else zoom.offset + event.calculatePan()
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(zoom) {
                if (zoom == null) return@pointerInput
                detectTapGestures(
                    onDoubleTap = { if (zoom.scale == 1f) zoom.scale = 2.5f else zoom.reset() },
                    onTap = { if (zoom.scale == 1f) onClose() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (src != null) {
            AsyncImage(
                File(src), null,
                Modifier.fillMaxSize().graphicsLayer {
                    if (zoom == null) return@graphicsLayer
                    scaleX = zoom.scale; scaleY = zoom.scale; translationX = zoom.offset.x; translationY = zoom.offset.y
                },
                contentScale = ContentScale.Fit,
                colorFilter = if (color) null else mutedMediaFilter(true),
            )
        } else Text("Загрузка…", color = Color.White)
        if (full == null && src != null) {
            Text("загружается в полном качестве…", color = Color(0xCCFFFFFF), modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 44.dp))
        }
    }
}

/** A video, downloaded on demand and played with the usual controls. */
@Composable
private fun VideoPlayer(req: VideoRequest, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val path = rememberLocalPath(req.video.video, true, 32)
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (path == null) {
            Text("Загрузка видео…", color = Color.White)
        } else {
            val player = remember(path) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
                    prepare()
                    playWhenReady = true
                }
            }
            DisposableEffect(player) { onDispose { player.release() } }
            AndroidView(
                factory = { PlayerView(it).apply { this.player = player } },
                modifier = Modifier.fillMaxSize().navigationBarsPadding().statusBarsPadding(),
            )
        }
        TextButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp)) {
            Text("✕", color = Color.White)
        }
    }
}
