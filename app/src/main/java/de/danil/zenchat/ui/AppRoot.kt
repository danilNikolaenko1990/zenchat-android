package de.danil.zenchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.drinkless.tdlib.TdApi

@Composable
fun AppRoot() {
    CrashReport()
    var configured by remember { mutableStateOf(store.started) }
    if (!configured) {
        ApiSetupScreen(onSaved = {
            app.credentials.load()?.let { app.boot(it) }
            configured = true
        })
        return
    }
    val auth by store.auth.collectAsStateWithLifecycle()
    if (auth !is TdApi.AuthorizationStateReady) {
        AuthScreen()
        return
    }
    Box(Modifier.fillMaxSize().background(zen.side)) {
        ChatLayer()
        if (Nav.settingsOpen) {
            BackHandler { Nav.settingsOpen = false }
            SettingsScreen(onClose = { Nav.settingsOpen = false })
        }
        OverlayHost()
        Nav.share?.let { key(it) { ShareScreen(it) } }
    }
}

/** The last crash, if any: its text, to copy and send to the developer. Shown once. */
@Composable
private fun CrashReport() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var text by remember { mutableStateOf(runCatching { app.crashFile().takeIf { it.isFile }?.readText() }.getOrNull()) }
    val t = text ?: return
    fun close() {
        app.crashFile().delete()
        text = null
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = ::close,
        title = { androidx.compose.material3.Text("Приложение упало в прошлый раз") },
        text = {
            androidx.compose.foundation.layout.Column(
                androidx.compose.ui.Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            ) {
                androidx.compose.material3.Text("Скопируйте текст ошибки и пришлите его разработчику.", fontSize = 14.sp)
                androidx.compose.material3.Text(t, fontSize = 11.sp, lineHeight = 13.sp)
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { copyToClipboard(context, t); close() }) { androidx.compose.material3.Text("Копировать") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = ::close) { androidx.compose.material3.Text("Закрыть") } },
    )
}

/**
 * The open chat lies over the chat list, like in Telegram: it slides in from the right, and slides out to the right
 * when closed — by ←, the system back gesture, or a swipe to the right anywhere in the chat (then it follows the
 * finger, with the list visible underneath).
 */
@Composable
private fun ChatLayer() = BoxWithConstraints(Modifier.fillMaxSize()) {
    val width = constraints.maxWidth.toFloat()
    val scope = rememberCoroutineScope()
    /** The chat drawn now: still the closed one while it slides out. */
    var shown by remember { mutableLongStateOf(Nav.chatId) }
    val offset = remember { Animatable(if (Nav.chatId != 0L) 0f else width) }
    val target = Nav.chatId
    LaunchedEffect(target) {
        if (target != 0L) {
            if (shown != target) {
                shown = target
                offset.snapTo(width)
            }
            offset.animateTo(0f, tween(260))
        } else if (shown != 0L) {
            offset.animateTo(width, tween(220))
            shown = 0
        }
    }
    ChatListScreen()
    val id = shown
    if (id == 0L) return@BoxWithConstraints
    val progress = (1f - offset.value / width).coerceIn(0f, 1f)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f * progress)))
    Box(Modifier.fillMaxSize().offset { IntOffset(offset.value.roundToInt(), 0) }) {
        key(id) {
            ChatScreen(
                id,
                backSwipe = Modifier.swipeToClose(
                    onDrag = { dx -> scope.launch { offset.snapTo((offset.value + dx).coerceIn(0f, width)) } },
                    onEnd = { velocity ->
                        if (offset.value > width * 0.35f || velocity > 1200f) Nav.chatId = 0
                        else scope.launch { offset.animateTo(0f, tween(180)) }
                    },
                ),
            )
        }
    }
}

/**
 * A drag to the right (only to the right: a drag to the left on a message is "reply") moves the screen; [onEnd]
 * gets the speed in px/s when the finger is lifted.
 */
private fun Modifier.swipeToClose(onDrag: (Float) -> Unit, onEnd: (Float) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
            if (over > 0) {
                change.consume()
                onDrag(over)
            }
        } ?: return@awaitEachGesture
        val tracker = VelocityTracker()
        tracker.addPosition(start.uptimeMillis, start.position)
        val finished = horizontalDrag(start.id) { change ->
            tracker.addPosition(change.uptimeMillis, change.position)
            onDrag(change.positionChange().x)
            change.consume()
        }
        onEnd(if (finished) tracker.calculateVelocity().x else 0f)
    }
}
