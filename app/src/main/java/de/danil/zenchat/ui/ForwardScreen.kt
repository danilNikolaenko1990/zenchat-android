package de.danil.zenchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.danil.zenchat.core.ChatKind
import de.danil.zenchat.core.normalize
import de.danil.zenchat.td.sendMessage
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/**
 * Forwarding like in Telegram: pick one or more chats (search by name), optionally add a comment, send. The message
 * (or the album) arrives there as a forward ("Переслано из …"); the comment goes just before it, as Telegram does.
 */
@Composable
fun ForwardScreen(messages: List<TdApi.Message>, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val scope = rememberCoroutineScope()
    val chats by store.chats.collectAsStateWithLifecycle()
    val settings = LocalSettings.current
    var query by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<List<Long>>(emptyList()) }
    var comment by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }

    val q = normalize(query.trim())
    // Channels are left out (posting there is not for me). The chats of the main list come first, in its order,
    // then the rest; chosen ones stay on top so they don't get lost while searching.
    val targets = chats.filter { it.kind != ChatKind.Channel }
    val main = targets.filter { store.isVisible(it, settings) }
    val byUse = main + targets.filter { it !in main }
    val list = byUse.filter { q.isEmpty() || normalize(it.title).contains(q) || it.id in chosen }
    val ordered = list.filter { it.id in chosen } + list.filter { it.id !in chosen }

    fun send() = scope.launch {
        if (chosen.isEmpty() || sending) return@launch
        sending = true
        val failed = mutableListOf<String>()
        val failedIds = mutableListOf<Long>()
        for (chatId in chosen) {
            try {
                if (comment.isNotBlank()) {
                    store.send(sendMessage(chatId, TdApi.InputMessageText().apply { text = TdApi.FormattedText(comment.trim(), emptyArray()) }))
                }
                store.send(TdApi.ForwardMessages().apply {
                    this.chatId = chatId
                    fromChatId = messages[0].chatId
                    messageIds = messages.map { it.id }.sorted().toLongArray()
                    sendCopy = false
                    removeCaption = false
                })
            } catch (e: Exception) {
                failed += "${store.chat(chatId)?.title ?: chatId}: ${e.message}"
                failedIds += chatId
            }
        }
        sending = false
        if (failed.isNotEmpty()) {
            errors = failed
            // Keep only the chats that failed chosen, to retry or drop them.
            chosen = failedIds
        } else onClose()
    }

    Column(Modifier.fillMaxSize().background(zen.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconText("←", onClick = onClose)
            Text("Переслать", color = zen.text, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            if (chosen.isNotEmpty()) Text(" · выбрано ${chosen.size}", color = zen.muted)
        }
        SearchField(query, "Кому: поиск чата или группы") { query = it }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(ordered, key = { it.id }) { c ->
                val on = c.id in chosen
                Row(
                    Modifier.fillMaxWidth().background(if (on) zen.out else zen.bg)
                        .clickable { chosen = if (on) chosen - c.id else chosen + c.id }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(c.id, c.title, c.photo, 40.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(c.title, color = zen.text, modifier = Modifier.weight(1f))
                    if (c.kind == ChatKind.Group) Text("группа ", color = zen.muted, fontSize = 13.sp)
                    Text(if (on) "✓" else "", color = zen.accent, fontSize = 18.sp)
                }
            }
            if (ordered.isEmpty()) item { Text("Ничего не найдено", color = zen.muted, modifier = Modifier.padding(16.dp)) }
        }
        if (errors.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Text("Не переслано:", color = zen.error)
                errors.forEach { Text(it, color = zen.error, fontSize = 13.sp) }
            }
        }
        HorizontalDivider(color = zen.line)
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).chip(zen.inBubble, 18.dp).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (comment.isEmpty()) Text("Комментарий (необязательно)", color = zen.muted)
                BasicTextField(comment, { comment = it }, textStyle = TextStyle(color = zen.text, fontSize = 16.sp), cursorBrush = SolidColor(zen.accent), modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { send() }, enabled = chosen.isNotEmpty() && !sending) {
                Text(if (sending) "Отправка…" else if (chosen.size > 1) "Переслать в ${chosen.size}" else "Переслать")
            }
        }
    }
}

@Composable
fun SearchField(value: String, placeholder: String, onChange: (String) -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).chip(zen.inBubble, 10.dp).padding(horizontal = 12.dp, vertical = 10.dp)) {
        if (value.isEmpty()) Text(placeholder, color = zen.muted)
        BasicTextField(value, onChange, singleLine = true, textStyle = TextStyle(color = zen.text, fontSize = 16.sp), cursorBrush = SolidColor(zen.accent), modifier = Modifier.fillMaxWidth())
    }
}
