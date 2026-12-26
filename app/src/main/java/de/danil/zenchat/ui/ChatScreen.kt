package de.danil.zenchat.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import de.danil.zenchat.core.albumMain
import de.danil.zenchat.core.albumRows
import de.danil.zenchat.core.insertMention
import de.danil.zenchat.core.isImageMime
import de.danil.zenchat.core.isOnline
import de.danil.zenchat.core.isSeen
import de.danil.zenchat.core.linksToMentions
import de.danil.zenchat.core.mentionMarkup
import de.danil.zenchat.core.mentionQuery
import de.danil.zenchat.core.mentionsToLinks
import de.danil.zenchat.core.plural
import de.danil.zenchat.core.statusText
import de.danil.zenchat.core.wrapSelection
import de.danil.zenchat.td.Attachment
import de.danil.zenchat.td.keepPasted
import de.danil.zenchat.td.readAttachment
import de.danil.zenchat.td.sendAttachments
import de.danil.zenchat.td.sendMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.lang.ref.Reference
import java.util.Date
import kotlin.reflect.KProperty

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

/** How many pictures can be picked at once; they go in albums of 10. */
private const val MAX_PICKED = 30

/** At the newest message (the list is reversed: item 0 is at the bottom), give or take a few pixels. */
private fun LazyListState.isAtBottom() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset < 50

/** The row's key in the list: its newest message, so an album keeps its place when more of it is loaded. */
private fun rowKey(row: List<TdApi.Message>) = row.first().id

private fun List<List<TdApi.Message>>.indexOfMessage(id: Long) = indexOfFirst { row -> row.any { it.id == id } }

/** The field's text and selection as one value, read and replaced together. */
private class FieldValue(private val state: TextFieldState) {
    operator fun getValue(owner: Any?, property: KProperty<*>) = TextFieldValue(state.text.toString(), state.selection)
    operator fun setValue(owner: Any?, property: KProperty<*>, value: TextFieldValue) = state.edit {
        replace(0, length, value.text)
        selection = value.selection
    }
}

/** The picture or file in a clipboard item; null for text (even when a link to something comes with it). */
private fun pastedUri(context: Context, item: ClipData.Item): Uri? = item.uri?.takeIf {
    it.scheme == ContentResolver.SCHEME_CONTENT && (item.text == null || isImageMime(context.contentResolver.getType(it)))
}

private class DeleteAsk(val message: TdApi.Message, val forAll: Boolean, val forSelf: Boolean)

private class Candidate(val userId: Long, val name: String, val username: String?)

@OptIn(ExperimentalFoundationApi::class)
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
    val list = rememberLazyListState()
    val density = LocalDensity.current
    var digestOpen by remember { mutableStateOf(false) }
    var forwarding by remember { mutableStateOf<List<TdApi.Message>?>(null) }
    /** Pictures or files picked and not sent yet: the screen for them is open. */
    var attach by remember { mutableStateOf<AttachDraft?>(null) }
    val active by app.active.collectAsStateWithLifecycle()
    /** The messages are really in front of the user: the app is in use and nothing covers the chat. */
    fun watching() = active && app.active.value && Nav.chatId == chatId && !Nav.settingsOpen && !digestOpen &&
        forwarding == null && attach == null && Overlays.photo == null && Overlays.video == null
    /** The chat is hidden until it's placed at the first unread message, so nothing below it counts as seen. */
    var ready by remember(chatId) { mutableStateOf(false) }
    /** The first message that came while nobody was looking at the chat, open at the bottom (0 = none). */
    var missedId by remember(chatId) { mutableLongStateOf(0L) }
    val ctl = remember(chatId) {
        ChatController(chatId, scope, beforeNewest = { m, before, next ->
            // The list holds on to the message it shows, so a new one would stay hidden below. Follow it when already
            // at the bottom, and always follow what is being sent from here; otherwise don't disturb the reading.
            if (m.sendingState is TdApi.MessageSendingStatePending || (list.isAtBottom() && watching())) {
                list.requestScrollToItem(0)
            } else if (!watching()) {
                if (ready && missedId == 0L && list.isAtBottom()) missedId = m.id
                // Nobody is looking: stay at the last seen message, however many come, so none is skipped as read.
                val anchor = albumRows(before).getOrNull(list.firstVisibleItemIndex)?.let(::rowKey)
                val index = if (anchor != null) albumRows(next).indexOfMessage(anchor) else -1
                if (index >= 0) list.requestScrollToItem(index, list.firstVisibleItemScrollOffset)
            }
        })
    }
    DisposableEffect(ctl) {
        ctl.start()
        onDispose { ctl.stop() }
    }
    BackHandler { Nav.chatId = 0 }

    var flashId by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var stickerSetId by remember { mutableLongStateOf(0L) }
    var panelOpen by remember { mutableStateOf(false) }
    var channelMenu by remember { mutableStateOf(false) }

    var replyTo by remember { mutableStateOf<TdApi.Message?>(null) }
    /** Text chosen in the answered message and quoted in the reply ("" for a plain reply). */
    var replyQuote by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<TdApi.Message?>(null) }
    var editOriginal by remember { mutableStateOf("") }
    /** "Delete this message?" over the field, after an edit erased all the text. */
    var deleteAsk by remember { mutableStateOf<DeleteAsk?>(null) }
    val input = remember { TextFieldState() }
    var field by remember<FieldValue> { FieldValue(input) }
    val focus = remember { FocusRequester() }
    val typingSignal = remember(chatId) { TypingSignal(chatId) }
    DisposableEffect(typingSignal) { onDispose { typingSignal.stop() } }

    /** Scrolls to a loaded message and highlights it for a moment. */
    fun flash(id: Long) {
        val index = ctl.rows.indexOfMessage(id)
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
        runCatching {
            store.send(sendMessage(chatId, TdApi.InputMessageText().apply { text = fromMarkdown(t); clearDraft = true }, reply?.id ?: 0, quote))
        }.onFailure { error = "Не отправлено: ${it.message}" }
    }

    var attachMenu by remember { mutableStateOf(false) }
    var attachError by remember { mutableStateOf<String?>(null) }
    /** How many sendings are still copying and compressing their files. */
    var preparing by remember { mutableIntStateOf(0) }

    /** Shows what is picked before sending; picked again from there, it is added to the rest. */
    fun attachAll(new: List<Attachment>, asFiles: Boolean) {
        val old = attach
        attachError = null
        attach = AttachDraft((old?.items.orEmpty() + new).distinctBy { it.uri }, old?.asFiles ?: asFiles)
    }
    fun picked(uris: List<Uri>, asFiles: Boolean) {
        if (uris.isNotEmpty()) scope.launch { attachAll(uris.map { readAttachment(context, it) }, asFiles) }
    }
    /** [content] is only held on to: the keyboard lets its picture be read as long as that object is alive. */
    fun pasted(uris: List<Uri>, content: Any) {
        if (editing != null) {
            error = "Сначала закончите редактирование — картинку можно отправить только новым сообщением"
            return
        }
        scope.launch {
            val new = uris.mapNotNull { uri ->
                runCatching { keepPasted(context, uri) }.onFailure { error = "Не вставлено: ${it.message}" }.getOrNull()
            }
            if (new.isNotEmpty()) attachAll(new, asFiles = false)
            Reference.reachabilityFence(content)
        }
    }
    /** "Вставить" in a field's menu and pictures from the keyboard: these go to the sending screen, text to the field. */
    val receiver = remember {
        ReceiveContentListener { content ->
            val uris = mutableListOf<Uri>()
            val rest = content.consume { item -> pastedUri(context, item)?.let(uris::add) == true }
            if (uris.isNotEmpty()) pasted(uris, content)
            rest
        }
    }
    val clipboard = remember { context.getSystemService(ClipboardManager::class.java) }
    fun pasteClipboard() {
        val clip = clipboard.primaryClip ?: return
        val items = (0 until clip.itemCount).map(clip::getItemAt)
        val uris = items.mapNotNull { pastedUri(context, it) }
        if (uris.isNotEmpty()) return pasted(uris, clip)
        val text = items.joinToString("\n") { it.coerceToText(context) }
        val s = field.selection
        field = TextFieldValue(field.text.replaceRange(s.min, s.max, text), TextRange(s.min + text.length))
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICKED)) { picked(it, asFiles = false) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked(it, asFiles = true) }
    fun pickPhotos() = photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun pickFiles() = try {
        filePicker.launch(arrayOf("*/*"))
    } catch (e: android.content.ActivityNotFoundException) {
        error = "На телефоне нет приложения для выбора файлов"
    }

    fun sendAttached(draft: AttachDraft, typed: String) {
        scope.launch {
            val text = typed.trim()
            val caption = if (text.isEmpty()) null else fromMarkdown(text)
            val max = runCatching { (store.send(TdApi.GetOption("message_caption_length_max")) as? TdApi.OptionValueInteger)?.value }.getOrNull()?.toInt() ?: 1024
            if (attach !== draft) return@launch // tapped twice, or changed meanwhile
            if (caption != null && caption.text.codePointCount(0, caption.text.length) > max) {
                attachError = "Подпись длиннее $max символов — Telegram такую не примет"
                return@launch
            }
            val reply = replyTo
            val quote = if (reply != null && replyQuote.isNotEmpty()) inputQuote(reply, replyQuote) else null
            attach = null
            attachError = null
            field = TextFieldValue("")
            replyTo = null
            typingSignal.stop()
            preparing++
            // In the app's scope: closing the chat must not stop the sending.
            app.scope.launch(Dispatchers.Main) {
                val result = try {
                    store.sendAttachments(context.applicationContext, chatId, draft.items, draft.asFiles, caption, reply?.id ?: 0, quote)
                } finally {
                    preparing--
                }
                if (result.errors.isEmpty()) return@launch
                val message = "Не отправлено: ${result.errors.joinToString("; ")}"
                if (Nav.chatId == chatId) error = message else Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
                // Nothing went out: give the text back.
                if (result.sent == 0 && field.text.isEmpty()) field = TextFieldValue(text, TextRange(text.length))
            }
        }
    }

    // The text has changed: the other side sees "печатает…".
    LaunchedEffect(input, typingSignal) {
        snapshotFlow { input.text.toString() }.drop(1).collect { text ->
            deleteAsk = null
            if (editing == null) {
                if (text.isNotBlank()) typingSignal.typed() else typingSignal.stop()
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
    val atBottom by remember { derivedStateOf { list.isAtBottom() } }
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index to list.layoutInfo.totalItemsCount }
            .collect { (last, total) -> if (last != null && last >= total - 10) ctl.loadOlder() }
    }
    LaunchedEffect(list) {
        snapshotFlow { list.isAtBottom() }
            .collect { atBottom -> if (atBottom) ctl.trimTo(KEEP_MESSAGES) }
    }
    /** Puts a loaded message near the top of the screen, with a bit of the previous one above it. */
    suspend fun placeAtTop(id: Long) {
        // The loaded messages must be in the list before scrolling to one of them.
        snapshotFlow { list.layoutInfo.totalItemsCount == ctl.rows.size }.first { it }
        val index = ctl.rows.indexOfMessage(id)
        if (index < 0) return
        val key = rowKey(ctl.rows[index])
        list.scrollToItem(index)
        // The list is reversed: without an offset the message would be at the bottom.
        val info = list.layoutInfo
        val size = info.visibleItemsInfo.firstOrNull { it.key == key }?.size ?: 0
        val height = info.viewportEndOffset - info.viewportStartOffset
        list.scrollToItem(index, size - height + with(density) { 56.dp.roundToPx() })
    }
    LaunchedEffect(ctl) {
        try {
            ctl.loadToFirstUnread()?.let { placeAtTop(it) }
        } finally {
            ready = true
        }
    }
    // Back in a chat that was left open at the bottom: go on from the first message that came meanwhile.
    val watchingNow = ready && watching()
    LaunchedEffect(watchingNow) {
        val id = missedId
        if (!watchingNow || id == 0L) return@LaunchedEffect
        missedId = 0
        placeAtTop(id)
    }
    // Read = really seen: only messages on the screen, and only while the user is looking at the chat.
    LaunchedEffect(ctl) {
        val enough = with(density) { 40.dp.roundToPx() }
        var before = emptySet<Long>()
        snapshotFlow {
            if (!ready || !watching()) return@snapshotFlow emptySet<Long>()
            val info = list.layoutInfo
            val end = info.viewportEndOffset - info.afterContentPadding
            info.visibleItemsInfo.filter { isSeen(it.offset, it.size, end, enough) }.mapNotNullTo(HashSet()) { it.key as? Long }
        }.collect { seen ->
            val new = seen - before
            ctl.markViewed(ctl.rows.filter { rowKey(it) in new }.flatMap { row -> row.map { it.id } })
            before = seen
        }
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

    Column(Modifier.fillMaxSize().then(backSwipe).background(zen.bg).imePadding().contentReceiver(receiver)) {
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
            // Not in Saved Messages: a rule for myself would work on my messages in every chat.
            if (chat != null && chat.kind != ChatKind.Channel && chat.userId != store.myUserId) ChatRulesMenu(chat)
        }
        HorizontalDivider(color = zen.line)
        PinnedBar(chatId, settings, ensureLoaded = { ctl.ensureLoaded(it) }, flash = ::flash)
        if (searchOpen) ChatSearch(chatId, ensureLoaded = { ctl.ensureLoaded(it) }, flash = ::flash, onClose = { searchOpen = false })

        Box(Modifier.weight(1f).fillMaxWidth().wallpaper(zen.wallpaper, zen.bg)) {
            LazyColumn(Modifier.fillMaxSize().alpha(if (ready) 1f else 0f), state = list, reverseLayout = true, userScrollEnabled = ready, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)) {
                items(ctl.rows, key = ::rowKey) { row ->
                    val m = if (row.size > 1) albumMain(row) else row[0]
                    // The same list while the row is the same, so typing below doesn't redraw every message.
                    val album = remember(row) { row.reversed() }
                    val reply = (m.replyTo as? TdApi.MessageReplyToMessage)?.messageId
                    Bubble(
                        m, showSender = isGroup && !m.isOutgoing && chat?.kind != ChatKind.Channel,
                        replied = reply?.let { ctl.replied[it] }, settings = settings,
                        lastReadOutboxId = chat?.lastReadOutboxMessageId ?: 0, actions = actions, flash = row.any { it.id == flashId },
                        album = album,
                    )
                }
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.End) {
                if ((chat?.unreadReactionCount ?: 0) > 0) Fab("♥", chat!!.unreadReactionCount, zen.error) { jumpTo(TdApi.SearchMessagesFilterUnreadReaction()) }
                if ((chat?.unreadMentionCount ?: 0) > 0) Fab("@", chat!!.unreadMentionCount, MentionOrange) { jumpTo(TdApi.SearchMessagesFilterUnreadMention()) }
                if (ready && (awayFromBottom || (!atBottom && (chat?.unreadCount ?: 0) > 0))) Fab("↓", chat?.unreadCount ?: 0, zen.side, zen.text) { scope.launch { list.animateScrollToItem(0) } }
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
            if (preparing > 0) BarRow("Готовлю к отправке…") {}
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
                if (editing == null) IconText("📎") { attachMenu = true }
                IconText("☺") { panelOpen = true }
                Box(Modifier.weight(1f).padding(vertical = 4.dp).chip(zen.bg, 18.dp).padding(horizontal = 12.dp, vertical = 9.dp)) {
                    if (field.text.isEmpty()) Text("Сообщение", color = zen.muted, fontSize = 16.sp)
                    BasicTextField(
                        input,
                        textStyle = TextStyle(color = zen.text, fontSize = 16.sp),
                        cursorBrush = SolidColor(zen.accent),
                        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 8),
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

    if (attachMenu) AttachMenu(
        onPhotos = ::pickPhotos, onFiles = ::pickFiles,
        onPaste = if (clipboard.hasPrimaryClip()) ::pasteClipboard else null, onClose = { attachMenu = false },
    )
    attach?.let { draft ->
        AttachScreen(
            draft, chat?.title.orEmpty(), attachError, typed = field,
            onChange = { attach = it },
            onAdd = { if (draft.pictures && !draft.asFiles) pickPhotos() else pickFiles() },
            onSend = { sendAttached(draft, it) },
            onClose = { attach = null; attachError = null; field = it },
            modifier = Modifier.contentReceiver(receiver),
        )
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
