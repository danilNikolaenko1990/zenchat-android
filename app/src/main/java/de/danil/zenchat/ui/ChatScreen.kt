package de.danil.zenchat.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.danil.zenchat.core.ChatKind
import de.danil.zenchat.core.Markers
import de.danil.zenchat.core.insertMention
import de.danil.zenchat.core.isOnline
import de.danil.zenchat.core.linksToMentions
import de.danil.zenchat.core.mentionMarkup
import de.danil.zenchat.core.mentionQuery
import de.danil.zenchat.core.mentionsToLinks
import de.danil.zenchat.core.plural
import de.danil.zenchat.core.statusText
import de.danil.zenchat.core.wrapSelection
import de.danil.zenchat.td.sendImage
import de.danil.zenchat.td.sendMessage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.util.Date

/** Formatting → markdown for the composer (**bold**, __italic__, ~~strike~~, ||spoiler||, `code`, [text](url)). */
suspend fun toMarkdown(f: TdApi.FormattedText): String =
    runCatching { store.send(TdApi.GetMarkdownText(mentionsToLinks(f))).text }.getOrDefault(f.text)

/** Composer text → formatted text: the same markdown, parsed by TDLib leniently (like Telegram Desktop). */
suspend fun fromMarkdown(text: String): TdApi.FormattedText =
    runCatching { linksToMentions(store.send(TdApi.ParseMarkdown(TdApi.FormattedText(text, emptyArray())))) }
        .getOrDefault(TdApi.FormattedText(text, emptyArray()))

/** The formatted text the user can edit: message text or media caption. */
private fun editableFormatted(m: TdApi.Message): TdApi.FormattedText = when (val c = m.content) {
    is TdApi.MessageText -> c.text
    is TdApi.MessagePhoto -> c.caption
    is TdApi.MessageVideo -> c.caption
    is TdApi.MessageAnimation -> c.caption
    is TdApi.MessageDocument -> c.caption
    is TdApi.MessageAudio -> c.caption
    is TdApi.MessageVoiceNote -> c.caption
    else -> null
} ?: TdApi.FormattedText("", emptyArray())

private class DeleteAsk(val message: TdApi.Message, val forAll: Boolean, val forSelf: Boolean)

private class Candidate(val userId: Long, val name: String, val username: String?)

@Composable
fun ChatScreen(chatId: Long, backSwipe: Modifier = Modifier) = Box(Modifier.fillMaxSize()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chats by store.chats.collectAsStateWithLifecycle()
    val typing by store.typing.collectAsStateWithLifecycle()
    store.usersVersion.collectAsStateWithLifecycle().value
    val settings = LocalSettings.current
    val chat = chats.firstOrNull { it.id == chatId } ?: store.chat(chatId)
    val isGroup = chat?.kind != ChatKind.Private
    val ctl = remember(chatId) { ChatController(chatId, scope) }
    DisposableEffect(ctl) {
        ctl.start()
        onDispose { ctl.stop() }
    }
    BackHandler { Nav.chatId = 0 }

    val list = rememberLazyListState()
    var flashId by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var digestOpen by remember { mutableStateOf(false) }
    var stickerSetId by remember { mutableLongStateOf(0L) }
    var forwarding by remember { mutableStateOf<TdApi.Message?>(null) }
    var panelOpen by remember { mutableStateOf(false) }
    var channelMenu by remember { mutableStateOf(false) }

    var replyTo by remember { mutableStateOf<TdApi.Message?>(null) }
    /** Text chosen in the answered message and quoted in the reply ("" for a plain reply). */
    var replyQuote by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<TdApi.Message?>(null) }
    var editOriginal by remember { mutableStateOf("") }
    /** "Delete this message?" over the field, after an edit erased all the text. */
    var deleteAsk by remember { mutableStateOf<DeleteAsk?>(null) }
    var field by remember { mutableStateOf(TextFieldValue("")) }
    val focus = remember { FocusRequester() }
    val typingSignal = remember(chatId) { TypingSignal(chatId) }
    DisposableEffect(typingSignal) { onDispose { typingSignal.stop() } }

    /** Scrolls to a loaded message and highlights it for a moment. */
    fun flash(id: Long) {
        val index = ctl.messages.indexOfFirst { it.id == id }
        if (index < 0) return
        scope.launch {
            list.animateScrollToItem(index, -200)
            flashId = 0
            delay(16)
            flashId = id
        }
    }

    /** Like Telegram: a tap on a reply's quote scrolls to the answered message (loading history if needed). */
    fun jumpToMessage(id: Long) = scope.launch {
        val found = ctl.ensureLoaded(id)
        if (found != null) flash(found) else error = "Исходное сообщение не найдено — возможно, удалено"
    }

    /** Jumps to the oldest unread mention / reply to me, or to the oldest message with new reactions. */
    fun jumpTo(filter: TdApi.SearchMessagesFilter) = scope.launch {
        val id = ctl.findOldestUnread(filter) ?: return@launch
        flash(id)
        // Seen now: this is what clears the mention / reaction counter (older messages aren't viewed automatically).
        if (app.active.value) store.post(TdApi.ViewMessages(chatId, longArrayOf(id), TdApi.MessageSourceChatHistory(), true))
    }

    fun cancelEdit() {
        editing = null
        field = TextFieldValue("")
    }

    fun startEdit(m: TdApi.Message) = scope.launch {
        replyTo = null
        val md = toMarkdown(editableFormatted(m))
        editOriginal = md
        editing = m
        field = TextFieldValue(md, TextRange(md.length))
        focus.requestFocus()
    }

    fun startReply(m: TdApi.Message, quote: String) {
        if (editing != null) cancelEdit()
        replyTo = m
        replyQuote = quote
        focus.requestFocus()
    }

    fun askDelete(m: TdApi.Message) = scope.launch {
        try {
            val p = store.send(TdApi.GetMessageProperties(m.chatId, m.id))
            if (!p.canBeDeletedForAllUsers && !p.canBeDeletedOnlyForSelf) error = "Это сообщение нельзя удалить"
            else deleteAsk = DeleteAsk(m, p.canBeDeletedForAllUsers, p.canBeDeletedOnlyForSelf)
        } catch (e: Exception) {
            error = e.message
        }
    }

    fun confirmDelete(revoke: Boolean) = scope.launch {
        val m = deleteAsk?.message ?: return@launch
        deleteAsk = null
        cancelEdit()
        runCatching { store.send(TdApi.DeleteMessages(m.chatId, longArrayOf(m.id), revoke)) }
            .onFailure { error = "Не удалено: ${it.message}" }
    }

    fun send() = scope.launch {
        val t = field.text.trim()
        val e = editing
        if (e != null) {
            // A caption can be removed; a text message erased completely means "delete it" (after asking).
            if (t.isEmpty() && e.content is TdApi.MessageText) {
                askDelete(e)
                return@launch
            }
            cancelEdit()
            if (t == editOriginal.trim()) return@launch
            val formatted = fromMarkdown(t)
            runCatching {
                if (e.content is TdApi.MessageText) {
                    store.send(TdApi.EditMessageText(e.chatId, e.id, null, TdApi.InputMessageText().apply { text = formatted }))
                } else {
                    store.send(TdApi.EditMessageCaption(e.chatId, e.id, null, formatted, false))
                }
            }.onFailure { error = "Не изменено: ${it.message}" }
            return@launch
        }
        if (t.isEmpty()) return@launch
        val reply = replyTo
        val quote = if (reply != null && replyQuote.isNotEmpty()) inputQuote(reply, replyQuote) else null
        field = TextFieldValue("")
        replyTo = null
        typingSignal.stop()
        list.scrollToItem(0)
        runCatching {
            store.send(sendMessage(chatId, TdApi.InputMessageText().apply { text = fromMarkdown(t); clearDraft = true }, reply?.id ?: 0, quote))
        }.onFailure { error = "Не отправлено: ${it.message}" }
    }

    /** Pictures go everywhere except chats where media are hidden. */
    val canSendMedia = app.zen.canSendMediaTo(chatId, settings)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val replyId = replyTo?.id ?: 0
        replyTo = null
        scope.launch {
            list.scrollToItem(0)
            uris.forEachIndexed { i, uri ->
                // Only the first picture answers the message being replied to.
                runCatching { store.sendImage(context, chatId, uri, if (i == 0) replyId else 0) }
                    .onFailure { error = "Картинка не отправлена: ${it.message}" }
            }
        }
    }

    // "@" autocomplete in groups: members matching what's typed after "@".
    val mq = if (chat?.kind != ChatKind.Private) mentionQuery(field.text, field.selection.end) else null
    var candidates by remember { mutableStateOf<List<Candidate>>(emptyList()) }
    LaunchedEffect(mq?.query, mq?.start, chatId) {
        if (mq == null) {
            candidates = emptyList()
            return@LaunchedEffect
        }
        delay(150)
        candidates = runCatching {
            store.send(TdApi.SearchChatMembers(chatId, mq.query, 20, null)).members
                .mapNotNull { (it.memberId as? TdApi.MessageSenderUser)?.userId }
                .filter { it != store.myUserId }
                .map { Candidate(it, store.userName(it), store.username(it)) }
        }.getOrDefault(emptyList())
    }

    // History: older messages near the top, "↓" away from the bottom, memory trimmed back at the bottom.
    val awayFromBottom by remember { derivedStateOf { list.firstVisibleItemIndex > 4 } }
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index to list.layoutInfo.totalItemsCount }
            .collect { (last, total) -> if (last != null && last >= total - 10) ctl.loadOlder() }
    }
    LaunchedEffect(list) {
        snapshotFlow { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 50 }
            .collect { atBottom -> if (atBottom) ctl.trimTo(KEEP_MESSAGES) }
    }
    LaunchedEffect(chatId) {
        searchOpen = false
        stickerSetId = 0
        digestOpen = false
    }

    val actions = remember(chatId) {
        BubbleActions(
            onReply = { m, q -> startReply(m, q) },
            onEdit = { startEdit(it) },
            onOpenSet = { stickerSetId = it },
            onJumpTo = { jumpToMessage(it) },
            onForward = { forwarding = it },
            onError = { error = it },
            onChanged = { ctl.replace(it) },
        )
    }

    Column(Modifier.fillMaxSize().then(backSwipe).background(zen.bg).imePadding()) {
        // Header: back, avatar, title with its subline (typing / presence / members), actions.
        Row(
            Modifier.fillMaxWidth().background(zen.side).statusBarsPadding().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconText("←") { Nav.chatId = 0 }
            if (chat != null) Avatar(chat.id, chat.title, chat.photo, 40.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(chat?.title.orEmpty(), color = zen.text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Always there, even empty, so the title never moves when someone starts typing.
                Box(Modifier.heightIn(min = 18.dp)) {
                    when {
                        typing[chatId] != null -> TypingIndicator(typing[chatId]!!)
                        chat?.kind == ChatKind.Private -> PresenceLine(chat.userId)
                        chat != null -> MembersLine(chatId, chat.kind == ChatKind.Channel)
                    }
                }
            }
            if (chat?.kind == ChatKind.Channel) Box {
                IconText("⋮") { channelMenu = true }
                ChannelMenu(chatId, channelMenu, { channelMenu = false }, onLeft = { Nav.chatId = 0 })
            }
            // "Мемасно/репостная": photos, videos, GIFs, links and forwards for a period.
            IconText("🖼") { digestOpen = true }
            IconText("🔍") { searchOpen = !searchOpen }
        }
        HorizontalDivider(color = zen.line)
        PinnedBar(chatId, settings, ensureLoaded = { ctl.ensureLoaded(it) }, flash = ::flash)
        if (searchOpen) ChatSearch(chatId, ensureLoaded = { ctl.ensureLoaded(it) }, flash = ::flash, onClose = { searchOpen = false })

        Box(Modifier.weight(1f).fillMaxWidth().wallpaper(zen.wallpaper, zen.bg)) {
            LazyColumn(Modifier.fillMaxSize(), state = list, reverseLayout = true, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)) {
                items(ctl.messages, key = { it.id }) { m ->
                    val reply = (m.replyTo as? TdApi.MessageReplyToMessage)?.messageId
                    Bubble(
                        m, showSender = isGroup && !m.isOutgoing && chat?.kind != ChatKind.Channel,
                        replied = reply?.let { ctl.replied[it] }, settings = settings,
                        lastReadOutboxId = chat?.lastReadOutboxMessageId ?: 0, actions = actions, flash = flashId == m.id,
                    )
                }
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.End) {
                if ((chat?.unreadReactionCount ?: 0) > 0) Fab("♥", chat!!.unreadReactionCount, zen.error) { jumpTo(TdApi.SearchMessagesFilterUnreadReaction()) }
                if ((chat?.unreadMentionCount ?: 0) > 0) Fab("@", chat!!.unreadMentionCount, MentionOrange) { jumpTo(TdApi.SearchMessagesFilterUnreadMention()) }
                if (awayFromBottom) Fab("↓", chat?.unreadCount ?: 0, zen.side, zen.text) { scope.launch { list.animateScrollToItem(0) } }
            }
        }
        error?.let {
            Text(
                it, color = Color.White, fontSize = 14.sp,
                modifier = Modifier.fillMaxWidth().background(zen.error).clickable { error = null }.padding(12.dp),
            )
        }

        // Composer.
        Column(Modifier.fillMaxWidth().background(zen.side).navigationBarsPadding()) {
            deleteAsk?.let { ask ->
                BarRow("Текст стёрт. Удалить сообщение?") {
                    if (ask.forAll) SmallButton("У всех", danger = true) { confirmDelete(true) }
                    if (ask.forSelf) SmallButton("Только у меня", danger = true) { confirmDelete(false) }
                    SmallButton("Отмена") { deleteAsk = null }
                }
            }
            editing?.let { m ->
                BarRow("Редактирование: ${app.zen.preview(m, settings)}") { IconText("✕") { cancelEdit() } }
            }
            replyTo?.let { m ->
                BarRow(
                    if (replyQuote.isNotEmpty()) "Цитата: ${store.senderName(m.senderId)}: «$replyQuote»"
                    else "Ответ: ${store.senderName(m.senderId)}: ${app.zen.preview(m, settings)}",
                ) { IconText("✕") { replyTo = null } }
            }
            if (candidates.isNotEmpty() && mq != null) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp).background(zen.bg)) {
                    items(candidates, key = { it.userId }) { c ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                val r = insertMention(field.text, mq.start, field.selection.end, mentionMarkup(c.userId, c.name, c.username))
                                field = TextFieldValue(r.text, TextRange(r.caret))
                            }.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Avatar(c.userId, c.name, store.user(c.userId)?.profilePhoto?.small, 30.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(c.name, color = zen.text)
                            c.username?.let { Text("  @$it", color = zen.muted, fontSize = 13.sp) }
                        }
                    }
                }
            }
            // Formatting of the selected text: the desktop's ⌘B / ⌘I / ⌘⇧X / ⌘⇧P / ⌘⇧M as buttons.
            if (!field.selection.collapsed) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Ж" to Markers.BOLD, "К" to Markers.ITALIC, "З̶" to Markers.STRIKE, "▒" to Markers.SPOILER, "</>" to Markers.CODE)
                        .forEach { (label, marker) ->
                            SmallButton(label) {
                                val w = wrapSelection(field.text, field.selection.min, field.selection.max, marker)
                                field = TextFieldValue(w.text, TextRange(w.start, w.end))
                            }
                        }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.Bottom) {
                if (canSendMedia && editing == null) IconText("📎") {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                IconText("☺") { panelOpen = true }
                Box(Modifier.weight(1f).padding(vertical = 4.dp).chip(zen.bg, 18.dp).padding(horizontal = 12.dp, vertical = 9.dp)) {
                    if (field.text.isEmpty()) Text("Сообщение", color = zen.muted, fontSize = 16.sp)
                    BasicTextField(
                        field,
                        { v ->
                            if (deleteAsk != null) deleteAsk = null
                            field = v
                            if (editing == null) {
                                if (v.text.isNotBlank()) typingSignal.typed() else typingSignal.stop()
                            }
                        },
                        textStyle = TextStyle(color = zen.text, fontSize = 16.sp),
                        cursorBrush = SolidColor(zen.accent),
                        maxLines = 8,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                val canSend = editing != null || field.text.isNotBlank()
                Box(
                    Modifier.padding(start = 6.dp, bottom = 2.dp).size(44.dp).clip(CircleShape)
                        .background(if (canSend) zen.accent else zen.line)
                        .clickable(enabled = canSend) { send() },
                    contentAlignment = Alignment.Center,
                ) { Text(if (editing != null) "✓" else "➤", color = zen.onAccent, fontSize = 20.sp) }
            }
        }
    }

    if (panelOpen) ComposerPanel(
        chatId = chatId,
        replyTo = replyTo?.id ?: 0,
        onEmoji = { e ->
            val s = field.selection
            val t = field.text.substring(0, s.min) + e + field.text.substring(s.max)
            field = TextFieldValue(t, TextRange(s.min + e.length))
        },
        onSent = { replyTo = null; panelOpen = false },
        onError = { error = it },
        onClose = { panelOpen = false },
    )
    if (stickerSetId != 0L) StickerSetSheet(stickerSetId, chatId, replyTo?.id ?: 0, onSent = { replyTo = null }, onClose = { stickerSetId = 0 })
    forwarding?.let { ForwardScreen(it) { forwarding = null } }
    if (digestOpen) DigestScreen(
        chatId,
        onClose = { digestOpen = false },
        onReply = { m, q -> digestOpen = false; startReply(m, q) },
        onEdit = { digestOpen = false; startEdit(it) },
        onShowInChat = { id -> digestOpen = false; jumpToMessage(id) },
    )
}

@Composable
private fun Fab(label: String, count: Int, bg: Color, fg: Color = Color.White, onClick: () -> Unit) {
    Box {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(bg).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Text(label, color = fg, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        if (count > 0) Box(Modifier.align(Alignment.TopEnd)) { CountBadge("$count", zen.accent, zen.onAccent) }
    }
}

@Composable
fun BarRow(text: String, buttons: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).heightIn(min = 30.dp).background(zen.accent))
        Spacer(Modifier.width(8.dp))
        Text(text, color = zen.text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        buttons()
    }
}

@Composable
fun SmallButton(label: String, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        label, color = when {
            !enabled -> zen.muted
            danger -> zen.error
            else -> zen.accent
        },
        fontSize = 14.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    )
}

/**
 * Tells the other side "печатает…" while I type: Telegram shows an action for ~5 s, so it's repeated every 4 s, and
 * cancelled when the text is sent or erased.
 */
private class TypingSignal(private val chatId: Long) {
    private var lastSent = 0L
    private fun action(a: TdApi.ChatAction) = store.post(TdApi.SendChatAction(chatId, null, "", a))
    fun typed() {
        if (!app.active.value || System.currentTimeMillis() - lastSent < 4000) return
        lastSent = System.currentTimeMillis()
        action(TdApi.ChatActionTyping())
    }
    fun stop() {
        if (lastSent == 0L) return
        lastSent = 0
        action(TdApi.ChatActionCancel())
    }
}

/** The line under a private chat's title: "в сети" or "был(а) …". */
@Composable
private fun PresenceLine(userId: Long) {
    val now = rememberNow(30_000)
    val statuses by store.statuses.collectAsStateWithLifecycle()
    if (userId == 0L || userId == store.myUserId) return
    val text = statusText(statuses[userId], Date(now))
    if (text.isEmpty()) return
    Text(text, color = if (isOnline(statuses[userId], now / 1000)) zen.accent else zen.muted, fontSize = 13.sp)
}

/** "12 участников" under a group's title, "3 400 подписчиков" under a channel's (as in Telegram). */
@Composable
private fun MembersLine(chatId: Long, channel: Boolean) {
    var count by remember(chatId) { mutableStateOf<Int?>(null) }
    LaunchedEffect(chatId) {
        count = runCatching {
            when (val t = store.send(TdApi.GetChat(chatId)).type) {
                is TdApi.ChatTypeSupergroup -> store.send(TdApi.GetSupergroup(t.supergroupId)).memberCount
                is TdApi.ChatTypeBasicGroup -> store.send(TdApi.GetBasicGroup(t.basicGroupId)).memberCount
                else -> null
            }
        }.getOrNull()?.takeIf { it > 0 }
    }
    val n = count ?: return
    val word = if (channel) plural(n.toLong(), "подписчик", "подписчика", "подписчиков") else plural(n.toLong(), "участник", "участника", "участников")
    Text("${String.format(java.util.Locale.forLanguageTag("ru"), "%,d", n)} $word", color = zen.muted, fontSize = 13.sp)
}
