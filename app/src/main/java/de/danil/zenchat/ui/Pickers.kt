package de.danil.zenchat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.danil.zenchat.core.EMOJI_GROUPS
import de.danil.zenchat.td.replyTo
import de.danil.zenchat.td.sendMessage
import de.danil.zenchat.td.sendSticker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** Remembered while the app runs, like the desktop's last opened pickers. */
private var lastPanelTab by mutableStateOf("emoji")
private var lastStickerTab by mutableStateOf("recent")

/**
 * The panel under the message field: emoji (recent first, then groups), stickers (recent, favorites and every
 * installed pack) and GIFs (saved ones, or a search through @gif like the official apps).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComposerPanel(
    chatId: Long,
    replyTo: Long,
    onEmoji: (String) -> Unit,
    onSent: () -> Unit,
    onError: (String) -> Unit,
    onClose: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = zen.bg) {
        Column(Modifier.fillMaxWidth().height(440.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("emoji" to "Эмодзи", "stickers" to "Стикеры", "gif" to "GIF").forEach { (k, label) ->
                    Text(
                        label, color = if (lastPanelTab == k) zen.onAccent else zen.text, fontWeight = FontWeight.Medium,
                        modifier = Modifier.chip(if (lastPanelTab == k) zen.accent else zen.inBubble, 16.dp)
                            .clickable { lastPanelTab = k }.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
            when (lastPanelTab) {
                "stickers" -> StickerTab(chatId, replyTo, onSent, onError)
                "gif" -> GifTab(chatId, replyTo, onSent, onError)
                else -> EmojiTab(onEmoji)
            }
        }
    }
}

@Composable
private fun EmojiTab(onPick: (String) -> Unit) {
    val recent by app.recentEmoji.list.collectAsStateWithLifecycle()
    val groups = (if (recent.isNotEmpty()) listOf("Недавние" to recent) else emptyList()) + EMOJI_GROUPS
    LazyVerticalGrid(GridCells.Adaptive(44.dp), Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        for ((name, list) in groups) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "h$name") {
                Text(name, color = zen.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 4.dp))
            }
            items(list, key = { "$name$it" }) { e ->
                Box(
                    Modifier.size(44.dp).clickable {
                        app.recentEmoji.used(e)
                        onPick(e)
                    },
                    contentAlignment = Alignment.Center,
                ) { Text(e, fontSize = 26.sp) }
            }
        }
    }
}

private class StickerTabDef(val key: String, val label: String, val cover: TdApi.Sticker?, val load: suspend () -> List<TdApi.Sticker>)

@Composable
private fun StickerTab(chatId: Long, replyTo: Long, onSent: () -> Unit, onError: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val fixed = remember {
        listOf(
            StickerTabDef("recent", "🕓", null) { store.send(TdApi.GetRecentStickers(false)).stickers.toList() },
            StickerTabDef("fav", "⭐", null) { store.send(TdApi.GetFavoriteStickers()).stickers.toList() },
        )
    }
    var tabs by remember { mutableStateOf(fixed) }
    var stickers by remember { mutableStateOf<List<TdApi.Sticker>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        runCatching { store.send(TdApi.GetInstalledStickerSets(TdApi.StickerTypeRegular())).sets }
            .onSuccess { sets ->
                tabs = fixed + sets.map { s ->
                    StickerTabDef(s.id.toString(), s.title, s.covers.firstOrNull()) { store.send(TdApi.GetStickerSet(s.id)).stickers.toList() }
                }
            }
            .onFailure { error = it.message }
    }
    val tab = tabs.firstOrNull { it.key == lastStickerTab } ?: tabs[0]
    LaunchedEffect(tab.key, tabs.size) {
        stickers = null
        runCatching { tab.load() }.onSuccess { stickers = it }.onFailure { error = it.message }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (t in tabs) {
            Box(
                Modifier.size(40.dp).chip(if (t.key == tab.key) zen.out else Color.Transparent, 8.dp).clickable { lastStickerTab = t.key },
                contentAlignment = Alignment.Center,
            ) {
                if (t.cover != null) StickerView(t.cover, 30.dp, still = true) else Text(t.label, fontSize = 20.sp)
            }
        }
    }
    error?.let { Text(it, color = zen.error, modifier = Modifier.padding(8.dp)) }
    // The grid gets its own non-null list: it re-reads its content lambda when the state changes, even after the
    // state was reset to null by switching to another tab.
    val shown = stickers
    when {
        shown == null -> Text("Загрузка…", color = zen.muted, modifier = Modifier.padding(12.dp))
        shown.isEmpty() -> Text(
            when (tab.key) {
                "fav" -> "Нет избранных стикеров"
                "recent" -> "Нет недавних стикеров"
                else -> "Пусто"
            },
            color = zen.muted, modifier = Modifier.padding(12.dp),
        )
        else -> LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.fillMaxWidth()) {
            items(shown) { s ->
                Box(Modifier.padding(4.dp), contentAlignment = Alignment.Center) {
                    StickerView(s, 72.dp, still = true, onClick = {
                        scope.launch {
                            runCatching { store.sendSticker(chatId, s, replyTo) }.onSuccess { onSent() }.onFailure { onError(it.message ?: "") }
                        }
                    })
                }
            }
        }
    }
}

private class GifItem(val key: String, val animation: TdApi.Animation, val send: suspend () -> Unit)

/** Id of Telegram's @gif inline bot, looked up once. */
private var gifBot: Long = 0

@Composable
private fun GifTab(chatId: Long, replyTo: Long, onSent: () -> Unit, onError: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<GifItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query, chatId) {
        error = null
        if (query.isNotBlank()) delay(400)
        try {
            items = if (query.isBlank()) {
                store.send(TdApi.GetSavedAnimations()).animations.map { a ->
                    GifItem("s${a.animation.id}", a) {
                        store.send(sendMessage(chatId, TdApi.InputMessageAnimation().apply {
                            animation = TdApi.InputAnimation().apply {
                                animation = TdApi.InputFileId(a.animation.id)
                                addedStickerFileIds = IntArray(0)
                                duration = a.duration
                                width = a.width
                                height = a.height
                            }
                        }, replyTo))
                    }
                }
            } else {
                if (gifBot == 0L) {
                    val c = store.send(TdApi.SearchPublicChat("gif"))
                    gifBot = (c.type as? TdApi.ChatTypePrivate)?.userId ?: error("no @gif bot")
                }
                val res = store.send(TdApi.GetInlineQueryResults(gifBot, chatId, null, query.trim(), ""))
                res.results.mapNotNull { it as? TdApi.InlineQueryResultAnimation }.map { r ->
                    // Result ids repeat between queries ("0", "1"…): include the query id.
                    GifItem("q${res.inlineQueryId}:${r.id}", r.animation) {
                        store.send(TdApi.SendInlineQueryResultMessage().apply {
                            this.chatId = chatId
                            this.replyTo = replyTo(replyTo)
                            queryId = res.inlineQueryId
                            resultId = r.id
                            hideViaBot = true
                        })
                    }
                }
            }
        } catch (e: Exception) {
            error = e.message
        }
    }
    Box(Modifier.fillMaxWidth().padding(8.dp).chip(zen.inBubble, 10.dp).padding(horizontal = 10.dp, vertical = 8.dp)) {
        if (query.isEmpty()) Text("Поиск GIF", color = zen.muted)
        BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(color = zen.text, fontSize = 16.sp), cursorBrush = SolidColor(zen.accent), modifier = Modifier.fillMaxWidth())
    }
    if (query.isBlank()) Text("Сохранённые GIF", color = zen.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp))
    error?.let { Text(it, color = zen.error, modifier = Modifier.padding(8.dp)) }
    if (items?.isEmpty() == true) {
        Text(if (query.isNotBlank()) "Ничего не найдено" else "Сохранённых GIF пока нет — найдите через поиск", color = zen.muted, modifier = Modifier.padding(12.dp))
    }
    LazyVerticalGrid(GridCells.Adaptive(116.dp), Modifier.fillMaxWidth()) {
        items(items.orEmpty()) { it ->
            Box(Modifier.padding(3.dp), contentAlignment = Alignment.Center) {
                AnimationView(it.animation, 110.dp, still = true, onClick = {
                    scope.launch { runCatching { it.send() }.onSuccess { onSent() }.onFailure { e -> onError(e.message ?: "") } }
                })
            }
        }
    }
}

/** A sticker pack opened from a sticker in the chat: browse, send one, add or remove the pack. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerSetSheet(setId: Long, chatId: Long, replyTo: Long, onSent: () -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var set by remember { mutableStateOf<TdApi.StickerSet?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    suspend fun load() = runCatching { store.send(TdApi.GetStickerSet(setId)) }.onSuccess { set = it }.onFailure { error = it.message }
    LaunchedEffect(setId) { load() }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = zen.bg) {
        Column(Modifier.fillMaxWidth().height(480.dp)) {
            Text(
                (set?.title ?: "Стикеры") + (set?.let { " · ${it.stickers.size}" } ?: ""),
                color = zen.text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            error?.let { Text(it, color = zen.error, modifier = Modifier.padding(16.dp)) }
            if (set == null && error == null) Text("Загрузка…", color = zen.muted, modifier = Modifier.padding(16.dp))
            set?.let { s ->
                LazyVerticalGrid(GridCells.Adaptive(96.dp), Modifier.weight(1f).fillMaxWidth()) {
                    items(s.stickers.toList()) { st ->
                        Box(Modifier.padding(4.dp), contentAlignment = Alignment.Center) {
                            StickerView(st, 90.dp, still = true, onClick = {
                                scope.launch {
                                    runCatching { store.sendSticker(chatId, st, replyTo) }
                                        .onSuccess { onSent(); onClose() }
                                        .onFailure { error = it.message }
                                }
                            })
                        }
                    }
                }
                Button(
                    onClick = {
                        scope.launch {
                            runCatching { store.send(TdApi.ChangeStickerSet(s.id, !s.isInstalled, false)) }
                                .onSuccess { load() }.onFailure { error = it.message }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = if (s.isInstalled) zen.error else zen.accent),
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Text(if (s.isInstalled) "Удалить набор" else "Добавить набор (${s.stickers.size})") }
            }
        }
    }
}
