package de.danil.zenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.danil.zenchat.core.ChatKind
import de.danil.zenchat.core.Contrast
import de.danil.zenchat.core.ReadStatus
import de.danil.zenchat.core.isOnline
import de.danil.zenchat.core.normalize
import de.danil.zenchat.core.readStatus
import de.danil.zenchat.td.ChatSummary
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

private fun connectionText(s: TdApi.ConnectionState?) = when (s) {
    is TdApi.ConnectionStateWaitingForNetwork -> "Ожидание сети…"
    is TdApi.ConnectionStateConnecting, is TdApi.ConnectionStateConnectingToProxy -> "Соединение…"
    is TdApi.ConnectionStateUpdating -> "Обновление…"
    else -> null
}

private val KIND_ICON = mapOf(ChatKind.Group to "👥", ChatKind.Channel to "📢")

private class ListTab(val key: String, val label: String)

private val TABS = listOf(ListTab("chats", "Все"), ListTab("private", "Личные"), ListTab("groups", "Группы"), ListTab("channels", "Каналы"))

/** Remembered while the app runs. */
private var lastTab by mutableStateOf("chats")

@Composable
fun ChatListScreen() {
    val chats by store.chats.collectAsStateWithLifecycle()
    val connection by store.connection.collectAsStateWithLifecycle()
    val typing by store.typing.collectAsStateWithLifecycle()
    val statuses by store.statuses.collectAsStateWithLifecycle()
    store.usersVersion.collectAsStateWithLifecycle().value
    val settings = LocalSettings.current
    val nowSec = rememberNow(30_000) / 1000
    var query by rememberSaveable { mutableStateOf("") }
    // "Все" holds private chats and groups; channels never mix with them and, turned off in the settings, are gone,
    // tab included.
    val tabs = TABS.filter { it.key != "channels" || settings.showChannels }.map { it.key }
    val q = normalize(query.trim())
    /** The chats of a tab (before the search). */
    fun chatsOf(tab: String) = when (tab) {
        "channels" -> chats.filter { it.kind == ChatKind.Channel }
        "private" -> chats.filter { it.kind == ChatKind.Private && store.isVisible(it, settings) }
        "groups" -> chats.filter { it.kind == ChatKind.Group && store.isVisible(it, settings) }
        else -> chats.filter { it.kind != ChatKind.Channel && store.isVisible(it, settings) }
    }
    val scope = rememberCoroutineScope()
    // Tabs switch by a tap on their chip or by swiping the list left / right.
    val pager = rememberPagerState(initialPage = tabs.indexOf(lastTab).coerceAtLeast(0)) { tabs.size }
    LaunchedEffect(pager.currentPage, tabs.size) { lastTab = tabs.getOrElse(pager.currentPage) { "chats" } }
    val tab = tabs.getOrElse(pager.currentPage) { "chats" }

    Column(Modifier.fillMaxSize().background(zen.side).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.weight(1f).chip(zen.inBubble, 10.dp).padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (query.isEmpty()) Text("Поиск", color = zen.muted, fontSize = 16.sp)
                BasicTextField(
                    query, { query = it }, singleLine = true,
                    textStyle = TextStyle(color = zen.text, fontSize = 16.sp),
                    cursorBrush = SolidColor(zen.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) IconText("✕") { query = "" }
            ContrastButton()
            IconText("⚙︎") { Nav.settingsOpen = true }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { i, key ->
                // The count is of chats with unread messages, like Telegram's folders.
                TabChip(TABS.first { it.key == key }.label, tab == key, count = chatsOf(key).count { it.unreadCount > 0 }) {
                    scope.launch { pager.animateScrollToPage(i) }
                }
            }
        }
        // The chat filter, one tap away: only contacts and the groups chosen in the settings, or everything.
        if (tab != "channels") Row(
            Modifier.fillMaxWidth().clickable { app.settings.update { it.copy(filterChats = !it.filterChats) } }
                .padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Только контакты и выбранные группы",
                color = if (settings.filterChats) zen.text else zen.muted, fontSize = 14.sp, modifier = Modifier.weight(1f),
            )
            Switch(
                checked = settings.filterChats,
                onCheckedChange = { v -> app.settings.update { it.copy(filterChats = v) } },
                modifier = Modifier.scale(0.8f),
                colors = SwitchDefaults.colors(checkedTrackColor = zen.accent, checkedThumbColor = zen.onAccent),
            )
        }
        Spacer(Modifier.height(6.dp))
        connectionText(connection)?.let {
            Text(it, color = zen.muted, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        }
        HorizontalDivider(color = zen.line)
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { tabs[it] }) { page ->
            val pageTab = tabs[page]
            val base = chatsOf(pageTab)
            val visible = base.filter { q.isEmpty() || normalize(it.title).contains(q) }
            LazyColumn(Modifier.fillMaxSize()) {
                if (visible.isEmpty()) item {
                    Text(
                        when {
                            q.isNotEmpty() -> "Ничего не найдено"
                            pageTab == "channels" -> "Вы не подписаны ни на один канал."
                            settings.filterChats && pageTab == "groups" -> "Нет групп для показа: включён фильтр — видны только группы, выбранные в настройках. Выключить его — переключатель выше."
                            settings.filterChats && pageTab == "private" -> "Нет чатов для показа: включён фильтр — видны только контакты. Выключить его — переключатель выше."
                            pageTab == "groups" -> "Вы не состоите ни в одной группе."
                            pageTab == "private" -> "Личных чатов пока нет."
                            settings.filterChats -> "Нет чатов для показа: включён фильтр — видны только контакты и группы, выбранные в настройках. Выключить его — переключатель выше."
                            else -> "Чатов пока нет."
                        },
                        color = zen.muted, modifier = Modifier.padding(20.dp),
                    )
                }
                items(visible, key = { it.id }) { chat ->
                    ChatRow(chat, typing[chat.id], statuses[chat.userId], nowSec, pageTab == "channels")
                }
            }
        }
    }
}

@Composable
fun IconText(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape).clickable(enabled = enabled, onClick = onClick).padding(10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 20.sp, color = if (enabled) zen.text else zen.muted) }
}

@Composable
private fun TabChip(label: String, chosen: Boolean, count: Int = 0, onClick: () -> Unit) {
    Row(
        Modifier.chip(if (chosen) zen.accent else zen.inBubble, 16.dp).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = if (chosen) zen.onAccent else zen.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        if (count > 0) {
            Spacer(Modifier.width(6.dp))
            Text("$count", color = if (chosen) zen.onAccent else zen.muted, fontSize = 13.sp)
        }
    }
}

private val CONTRAST_NEXT = mapOf(Contrast.Normal to Contrast.Soft, Contrast.Soft to Contrast.High, Contrast.High to Contrast.Normal)

/** One tap away: normal → muted → high contrast → normal, on top of any theme. */
@Composable
private fun ContrastButton() {
    val contrast = LocalSettings.current.contrast
    IconText("◐") { app.settings.update { it.copy(contrast = CONTRAST_NEXT.getValue(contrast)) } }
}

@Composable
private fun ChatRow(chat: ChatSummary, typing: String?, status: TdApi.UserStatus?, nowSec: Long, channelTab: Boolean) {
    val settings = LocalSettings.current
    val m = chat.lastMessage
    val text = if (m == null) "" else {
        val prefix = when {
            m.isOutgoing -> "Вы: "
            chat.kind == ChatKind.Group -> store.senderName(m.senderId) + ": "
            else -> ""
        }
        prefix + app.zen.preview(m, settings)
    }
    val muted = store.isMuted(chat)
    var menu by rememberSaveable(chat.id) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth()
            .combinedClickableCompat(onClick = { Nav.openChat(chat.id) }, onLongClick = if (channelTab) ({ menu = true }) else null)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(
            chat.id, chat.title, chat.photo, 52.dp,
            online = chat.kind == ChatKind.Private && chat.userId != store.myUserId && isOnline(status, nowSec),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                (KIND_ICON[chat.kind]?.let { "$it " } ?: "") + chat.title,
                color = zen.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            if (typing != null) TypingIndicator(typing)
            else Row(verticalAlignment = Alignment.CenterVertically) {
                if (m?.isOutgoing == true) {
                    TickIcon(readStatus(m, chat.lastReadOutboxMessageId) ?: ReadStatus.Sent, zen.accent)
                    Spacer(Modifier.width(3.dp))
                }
                Text(text, color = zen.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (chat.unreadReactionCount > 0) CountBadge("♥", zen.error)
            if (chat.unreadMentionCount > 0) CountBadge("@", MentionOrange)
            if (chat.unreadCount > 0) CountBadge("${chat.unreadCount}", if (muted) zen.muted else zen.accent, if (muted) zen.side else zen.onAccent)
            if (chat.id in settings.notifyChannelIds) Text("🔔", fontSize = 13.sp)
        }
        if (channelTab) {
            Box {
                IconText("⋮") { menu = true }
                ChannelMenu(chat.id, menu, { menu = false }, onLeft = {})
            }
        }
    }
}

/**
 * A channel's menu (⋮ in the channels list and in the open channel's header): notifications about new posts,
 * mark as read, unsubscribe.
 */
@Composable
fun ChannelMenu(chatId: Long, open: Boolean, onDismiss: () -> Unit, onLeft: () -> Unit) {
    val settings = LocalSettings.current
    val scope = rememberCoroutineScope()
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val chat = store.chat(chatId)
    val notify = chatId in settings.notifyChannelIds
    DropdownMenu(expanded = open, onDismissRequest = onDismiss, containerColor = zen.bg) {
        DropdownMenuItem(
            text = { Text(if (notify) "🔕 Не уведомлять о постах" else "🔔 Уведомлять о новых постах") },
            onClick = {
                app.settings.update { s ->
                    s.copy(notifyChannelIds = if (notify) s.notifyChannelIds - chatId else s.notifyChannelIds + chatId)
                }
                onDismiss()
            },
        )
        DropdownMenuItem(
            text = { Text("✓ Отметить прочитанным") },
            enabled = (chat?.unreadCount ?: 0) > 0,
            onClick = {
                chat?.lastMessage?.id?.let { last ->
                    store.post(TdApi.ViewMessages(chatId, longArrayOf(last), TdApi.MessageSourceChatHistory(), true))
                }
                onDismiss()
            },
        )
        chat?.let { ChatRuleItems(it) }
        DropdownMenuItem(text = { Text("🚪 Отписаться", color = zen.error) }, onClick = { onDismiss(); confirmLeave = true })
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false; error = null },
            text = { Text(error ?: "Отписаться от «${chat?.title.orEmpty()}»?") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            store.send(TdApi.LeaveChat(chatId))
                            app.settings.update { it.copy(notifyChannelIds = it.notifyChannelIds - chatId) }
                            confirmLeave = false
                            onLeft()
                        } catch (e: Exception) {
                            error = e.message
                        }
                    }
                }) { Text("Отписаться", color = zen.error) }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false; error = null }) { Text("Отмена") } },
        )
    }
}
