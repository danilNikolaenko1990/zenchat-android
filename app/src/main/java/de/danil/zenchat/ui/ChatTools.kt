package de.danil.zenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.danil.zenchat.core.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

private fun searchRequest(chatId: Long, query: String, from: Long, limit: Int, filter: TdApi.SearchMessagesFilter?) =
    TdApi.SearchChatMessages().apply {
        this.chatId = chatId
        this.query = query
        fromMessageId = from
        offset = 0
        this.limit = limit
        this.filter = filter
    }

/**
 * Pinned messages bar under the chat header, like Telegram: shows one pinned message; a tap jumps to it and then
 * moves the bar to the next older pin. ✕ unpins the shown one.
 */
@Composable
fun PinnedBar(chatId: Long, settings: Settings, ensureLoaded: suspend (Long) -> Long?, flash: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    var pins by remember(chatId) { mutableStateOf<List<TdApi.Message>>(emptyList()) }
    var index by remember(chatId) { mutableIntStateOf(0) }
    var error by remember(chatId) { mutableStateOf<String?>(null) }
    suspend fun load() {
        pins = runCatching { store.send(searchRequest(chatId, "", 0, 100, TdApi.SearchMessagesFilterPinned())).messages.toList() }
            .getOrDefault(emptyList())
        index = index.coerceAtMost((pins.size - 1).coerceAtLeast(0))
    }
    LaunchedEffect(chatId) {
        load()
        store.updates.collect { u ->
            val relevant = when (u) {
                is TdApi.UpdateMessageIsPinned -> u.chatId == chatId
                is TdApi.UpdateDeleteMessages -> u.chatId == chatId
                is TdApi.UpdateChatAction -> false
                else -> false
            }
            if (relevant) load()
        }
    }
    if (pins.isEmpty()) return
    val current = pins[index.coerceIn(0, pins.size - 1)]
    Row(Modifier.fillMaxWidth().background(zen.side).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier.weight(1f).clickable {
                scope.launch {
                    val id = ensureLoaded(current.id)
                    if (id != null) flash(id) else error = "Сообщение слишком далеко в истории"
                    index = (index + 1) % pins.size
                }
            }.padding(vertical = 6.dp),
        ) {
            Text("📌 Закреплённое" + if (pins.size > 1) " ${index + 1} из ${pins.size}" else "", color = zen.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(error ?: app.zen.preview(current, settings), color = zen.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconText("✕") {
            scope.launch {
                runCatching { store.send(TdApi.UnpinChatMessage(chatId, current.id)) }
                    .onSuccess { load() }
                    .onFailure { error = "Не удалось открепить: ${it.message}" }
            }
        }
    }
    HorizontalDivider(color = zen.line)
}

/**
 * Search bar under the chat header: Telegram's server-side search in this chat, newest match first.
 * ▲ goes to an older match, ▼ to a newer one.
 */
@Composable
fun ChatSearch(chatId: Long, ensureLoaded: suspend (Long) -> Long?, flash: (Long) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var ids by remember { mutableStateOf<List<Long>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var index by remember { mutableIntStateOf(-1) }
    var status by remember { mutableStateOf<String?>(null) }
    var next by remember { mutableLongStateOf(0L) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    suspend fun go(list: List<Long>, i: Int) {
        index = i
        status = "Загрузка…"
        val id = ensureLoaded(list[i])
        status = if (id != null) null else "Сообщение слишком далеко в истории"
        if (id != null) flash(id)
    }

    LaunchedEffect(query, chatId) {
        val q = query.trim()
        ids = emptyList()
        total = 0
        index = -1
        status = null
        if (q.isEmpty()) return@LaunchedEffect
        delay(350)
        try {
            val r = store.send(searchRequest(chatId, q, 0, 50, null))
            val list = r.messages.map { it.id }
            next = r.nextFromMessageId
            ids = list
            total = r.totalCount
            if (list.isNotEmpty()) go(list, 0) else status = "Ничего не найдено"
        } catch (e: Exception) {
            status = e.message
        }
    }

    fun older() = scope.launch {
        if (index + 1 < ids.size) return@launch go(ids, index + 1)
        if (next == 0L) return@launch
        val r = runCatching { store.send(searchRequest(chatId, query.trim(), next, 50, null)) }.getOrNull() ?: return@launch
        next = r.nextFromMessageId
        val list = ids + r.messages.map { it.id }.filter { it !in ids }
        ids = list
        if (index + 1 < list.size) go(list, index + 1)
    }

    Row(Modifier.fillMaxWidth().background(zen.side).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).chip(zen.bg, 10.dp).padding(horizontal = 10.dp, vertical = 8.dp)) {
            if (query.isEmpty()) Text("Поиск по чату", color = zen.muted)
            BasicTextField(
                query, { query = it }, singleLine = true,
                textStyle = TextStyle(color = zen.text, fontSize = 16.sp), cursorBrush = SolidColor(zen.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { older() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(status ?: if (ids.isNotEmpty()) "${index + 1} из $total" else "", color = zen.muted, fontSize = 13.sp)
        IconText("▲", enabled = ids.isNotEmpty()) { older() }
        IconText("▼", enabled = index > 0) { scope.launch { if (index > 0) go(ids, index - 1) } }
        IconText("✕", onClick = onClose)
    }
    HorizontalDivider(color = zen.line)
}
