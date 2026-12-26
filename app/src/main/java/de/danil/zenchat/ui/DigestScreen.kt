package de.danil.zenchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.danil.zenchat.core.DigestKind
import de.danil.zenchat.core.DigestUnit
import de.danil.zenchat.core.SeenFilter
import de.danil.zenchat.core.dayTitle
import de.danil.zenchat.core.digestKinds
import de.danil.zenchat.core.isBlockedForward
import de.danil.zenchat.core.mediaMuted
import de.danil.zenchat.core.periodLabel
import de.danil.zenchat.core.periodSeconds
import de.danil.zenchat.core.sameDay
import de.danil.zenchat.core.showEverything
import org.drinkless.tdlib.TdApi

/** History scanned at most (a busy group over many days); the screen says when it stopped there. */
private const val MAX_SCANNED = 20000

private val FILTERS = listOf(
    null to "Всё",
    DigestKind.Photo to "Фото",
    DigestKind.Video to "Видео",
    DigestKind.Gif to "GIF",
    DigestKind.Link to "Ссылки",
    DigestKind.Forward to "Репосты",
)

private val SEEN_FILTERS = listOf(SeenFilter.Unseen to "Непросмотренные", SeenFilter.Seen to "Просмотренные", SeenFilter.All to "Все")

private enum class LoadState { Loading, Done, Capped, Error }

/**
 * "Мемасно/репостная" (media for a period): photos, videos, GIFs, links and forwards of one chat from the chosen
 * number of hours or days ago until now, oldest first, with who sent them. Reactions set here show in the chat as
 * usual; "reply" goes back to the chat with the message quoted in the field.
 */
@Composable
fun DigestScreen(
    chatId: Long,
    onClose: () -> Unit,
    onReply: (TdApi.Message, String) -> Unit,
    onEdit: (TdApi.Message) -> Unit,
    onShowInChat: (Long) -> Unit,
) = Box(Modifier.fillMaxSize()) {
    BackHandler(onBack = onClose)
    val settings = LocalSettings.current
    var amountText by remember { mutableStateOf(settings.digestAmount.toString()) }
    var unit by remember { mutableStateOf(settings.digestUnit) }
    /** The period actually loaded (the inputs may be edited without applying yet). */
    var period by remember { mutableStateOf(settings.digestAmount to settings.digestUnit) }
    var items by remember { mutableStateOf<List<TdApi.Message>>(emptyList()) }
    var scanned by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf(LoadState.Loading) }
    /** A kind, everything (null), or the forwards of ignored sources (hidden from every other filter). */
    var filter by remember { mutableStateOf<DigestKind?>(null) }
    var ignoredFilter by remember { mutableStateOf(false) }
    var forwarding by remember { mutableStateOf<List<TdApi.Message>?>(null) }
    app.seen.version.collectAsStateWithLifecycle().value

    // Everything is shown here, whatever zen hides in the chat itself: the screen is opened to see the media.
    val shown = remember(settings, ignoredFilter) { showEverything(settings, ignoredFilter) }

    LaunchedEffect(chatId, period) {
        val since = System.currentTimeMillis() / 1000 - periodSeconds(period.first, period.second)
        items = emptyList()
        scanned = 0
        state = LoadState.Loading
        try {
            var from = 0L
            var count = 0
            val found = mutableListOf<TdApi.Message>()
            while (true) {
                val got = store.send(TdApi.GetChatHistory(chatId, from, 0, 100, false)).messages
                // A batch starts with the message it is asked from: only older ones are new.
                val batch = if (from != 0L) got.filter { it.id < from } else got.toList()
                if (batch.isEmpty()) break
                val inPeriod = batch.filter { it.date >= since }
                found += inPeriod.filter { digestKinds(it).isNotEmpty() }
                count += batch.size
                scanned = count
                items = found.sortedBy { it.id }
                if (inPeriod.size < batch.size) break // reached messages older than the period
                if (count >= MAX_SCANNED) {
                    state = LoadState.Capped
                    return@LaunchedEffect
                }
                from = batch.last().id
            }
            state = LoadState.Done
        } catch (e: Exception) {
            state = LoadState.Error
        }
    }

    // Reactions, edits and deletions made here or elsewhere; new media arriving while the screen is open.
    LaunchedEffect(chatId) {
        store.updates.collect { u ->
            fun has(id: Long) = items.any { it.id == id }
            when (u) {
                is TdApi.UpdateMessageInteractionInfo -> if (u.chatId == chatId && has(u.messageId))
                    items = items.map { if (it.id == u.messageId) copyOf(it).apply { interactionInfo = u.interactionInfo } else it }
                is TdApi.UpdateDeleteMessages -> if (u.chatId == chatId && u.isPermanent) {
                    val ids = u.messageIds.toHashSet()
                    items = items.filter { it.id !in ids }
                }
                is TdApi.UpdateMessageContent, is TdApi.UpdateMessageEdited -> {
                    val (cid, mid) = if (u is TdApi.UpdateMessageContent) u.chatId to u.messageId else (u as TdApi.UpdateMessageEdited).chatId to u.messageId
                    if (cid == chatId && has(mid)) runCatching { store.send(TdApi.GetMessage(chatId, mid)) }.getOrNull()
                        ?.let { fresh -> items = items.map { if (it.id == fresh.id) fresh else it } }
                }
                is TdApi.UpdateNewMessage -> if (u.message.chatId == chatId && digestKinds(u.message).isNotEmpty() && !has(u.message.id))
                    items = items + u.message
                is TdApi.UpdateMessageSendSucceeded -> if (u.message.chatId == chatId && has(u.oldMessageId))
                    items = items.filter { it.id != u.message.id }.map { if (it.id == u.oldMessageId) u.message else it }
                is TdApi.UpdateMessageSendFailed -> if (u.message.chatId == chatId && has(u.oldMessageId))
                    items = items.filter { it.id != u.message.id }.map { if (it.id == u.oldMessageId) u.message else it }
            }
        }
    }

    fun apply() {
        val n = (amountText.toIntOrNull() ?: 1).coerceAtLeast(1)
        amountText = n.toString()
        app.settings.update { it.copy(digestAmount = n, digestUnit = unit) }
        period = n to unit
    }

    val seenFilter = settings.digestSeenFilter
    val ignored = items.filter { isBlockedForward(it.forwardInfo, settings.blockedForwards) }
    val regular = if (ignored.isNotEmpty()) items.filter { !isBlockedForward(it.forwardInfo, settings.blockedForwards) } else items
    val ofKind = when {
        ignoredFilter -> ignored
        filter == null -> regular
        else -> regular.filter { filter in digestKinds(it) }
    }
    val seenCount = ofKind.count { app.seen.isSeen(chatId, it.id) }
    val visible = if (seenFilter == SeenFilter.All) ofKind else ofKind.filter { app.seen.isSeen(chatId, it.id) == (seenFilter == SeenFilter.Seen) }
    val counts = HashMap<DigestKind?, Int>().apply {
        put(null, regular.size)
        for (m in regular) for (k in digestKinds(m)) put(k, (get(k) ?: 0) + 1)
    }
    val seenCounts = mapOf(SeenFilter.Unseen to ofKind.size - seenCount, SeenFilter.Seen to seenCount, SeenFilter.All to ofKind.size)
    val unseenShown = visible.filter { !app.seen.isSeen(chatId, it.id) }.map { it.id }
    /** Photos here are muted (muted colors, or this group chosen for it): then the screen offers color. */
    val muted = mediaMuted(chatId, settings)
    val vivid = muted && settings.digestColor
    val lastReadOutbox = store.chat(chatId)?.lastReadOutboxMessageId ?: 0

    val actions = remember(chatId) {
        BubbleActions(
            onReply = onReply, onEdit = onEdit, onOpenSet = {}, onJumpTo = onShowInChat,
            onForward = { forwarding = it }, onError = {}, onChanged = { fresh -> items = items.map { if (it.id == fresh.id) fresh else it } },
        )
    }

    Column(Modifier.fillMaxSize().background(zen.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconText("←", onClick = onClose)
            Column(Modifier.weight(1f)) {
                Text("Мемасно/репостная ${periodLabel(period.first, period.second)}", color = zen.text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Text(store.chat(chatId)?.title.orEmpty(), color = zen.muted, fontSize = 13.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("за последние", color = zen.text)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.width(56.dp).chip(zen.inBubble, 8.dp).padding(horizontal = 8.dp, vertical = 6.dp)) {
                BasicTextField(
                    amountText, { amountText = it.filter(Char::isDigit).take(4) }, singleLine = true,
                    textStyle = TextStyle(color = zen.text, fontSize = 16.sp), cursorBrush = SolidColor(zen.accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            Spacer(Modifier.width(6.dp))
            Chip("часов", unit == DigestUnit.Hours) { unit = DigestUnit.Hours }
            Spacer(Modifier.width(4.dp))
            Chip("дней", unit == DigestUnit.Days) { unit = DigestUnit.Days }
            if (amountText.toIntOrNull() != period.first || unit != period.second) SmallButton("Показать") { apply() }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((k, label) in FILTERS) {
                val n = counts[k] ?: 0
                Chip("$label $n", !ignoredFilter && filter == k, enabled = n > 0 || (!ignoredFilter && filter == k)) { filter = k; ignoredFilter = false }
            }
            Chip("🚫 Заигноренные ${ignored.size}", ignoredFilter, enabled = ignored.isNotEmpty() || ignoredFilter) { ignoredFilter = true }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((k, label) in SEEN_FILTERS) {
                Chip("$label ${seenCounts[k]}", k == seenFilter) { app.settings.update { it.copy(digestSeenFilter = k) } }
            }
            SmallButton("✓ Отметить все", enabled = unseenShown.isNotEmpty()) { app.seen.setSeen(chatId, unseenShown, true) }
            if (muted) SmallButton(if (settings.digestColor) "◐ Приглушить" else "◐ Цвет") {
                app.settings.update { it.copy(digestColor = !it.digestColor) }
            }
        }
        when (state) {
            LoadState.Loading -> "Просматриваю историю… $scanned"
            LoadState.Capped -> "Показаны последние $MAX_SCANNED сообщений периода"
            LoadState.Error -> "Не удалось загрузить историю"
            LoadState.Done -> null
        }?.let { Text(it, color = zen.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
        HorizontalDivider(color = zen.line)
        LazyColumn(Modifier.weight(1f).fillMaxWidth().wallpaper(zen.wallpaper, zen.bg)) {
            items(visible.withIndex().toList(), key = { it.value.id }) { (i, m) ->
                if (i == 0 || !sameDay(visible[i - 1].date, m.date)) {
                    Text(
                        dayTitle(m.date), color = zen.text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
                    )
                }
                val seen = app.seen.isSeen(chatId, m.id)
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                    Box(
                        Modifier.padding(start = 6.dp, top = 6.dp).size(30.dp).clip(CircleShape)
                            .background(if (seen) zen.accent else zen.bg.copy(alpha = 0.8f))
                            .clickable { app.seen.setSeen(chatId, listOf(m.id), !seen) },
                        contentAlignment = Alignment.Center,
                    ) { Text("✓", color = if (seen) zen.onAccent else zen.muted, fontWeight = FontWeight.Bold) }
                    Column(Modifier.weight(1f)) {
                        Bubble(
                            m, showSender = true,
                            replied = null, settings = shown, lastReadOutboxId = lastReadOutbox,
                            actions = actions, vivid = vivid,
                        )
                        Text(
                            (if (seen) "Просмотрено · " else "") + "Показать в чате", color = zen.muted, fontSize = 13.sp,
                            modifier = Modifier.padding(start = 48.dp).clickable { onShowInChat(m.id) }.padding(vertical = 4.dp),
                        )
                    }
                }
            }
            if (state != LoadState.Loading && visible.isEmpty()) item {
                Text(
                    if (ofKind.isNotEmpty() && seenFilter == SeenFilter.Unseen) "Всё просмотрено"
                    else "Ничего не нашлось ${periodLabel(period.first, period.second)}",
                    color = zen.muted, modifier = Modifier.padding(20.dp),
                )
            }
        }
    }
    forwarding?.let { ForwardScreen(it) { forwarding = null } }
}

@Composable
fun Chip(label: String, chosen: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        label,
        color = when {
            chosen -> zen.onAccent
            enabled -> zen.text
            else -> zen.muted
        },
        fontSize = 14.sp,
        modifier = Modifier.chip(if (chosen) zen.accent else zen.inBubble, 14.dp).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}
