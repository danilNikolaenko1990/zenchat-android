package de.danil.zenchat.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.danil.zenchat.core.ChatKind
import de.danil.zenchat.core.MessageBody
import de.danil.zenchat.core.ReadStatus
import de.danil.zenchat.core.Settings
import de.danil.zenchat.core.dateTime
import de.danil.zenchat.core.forwardKey
import de.danil.zenchat.core.forwardNotice
import de.danil.zenchat.core.hiddenAlbumLabel
import de.danil.zenchat.core.isBlockedForward
import de.danil.zenchat.core.isJumboEmoji
import de.danil.zenchat.core.isYouTubeUrl
import de.danil.zenchat.core.mediaMuted
import de.danil.zenchat.core.messageTime
import de.danil.zenchat.core.mosaic
import de.danil.zenchat.core.reactionLabel
import de.danil.zenchat.core.readStatus
import de.danil.zenchat.core.sameReaction
import de.danil.zenchat.core.tileRatio
import de.danil.zenchat.core.withBlocked
import de.danil.zenchat.core.youTubeLink
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import kotlin.math.roundToInt

/** What a bubble can ask its chat to do. */
class BubbleActions(
    /** [quote]: a piece of this message's text to quote in the reply ("" for a plain reply). */
    val onReply: (TdApi.Message, String) -> Unit,
    val onEdit: (TdApi.Message) -> Unit,
    val onOpenSet: (Long) -> Unit,
    /** A tap on the quote of a reply: go to the message it answers. */
    val onJumpTo: ((Long) -> Unit)?,
    /** All the messages of an album, or the only one. */
    val onForward: (List<TdApi.Message>) -> Unit,
    /** Errors of actions started inside a bubble (reactions) go to the chat's error bar. */
    val onError: (String) -> Unit,
    /** A message changed here (a reaction): shown at once. */
    val onChanged: (TdApi.Message) -> Unit,
)

fun messageText(m: TdApi.Message): String = when (val c = m.content) {
    is TdApi.MessageText -> c.text.text
    is TdApi.MessagePhoto -> c.caption?.text.orEmpty()
    is TdApi.MessageVideo -> c.caption?.text.orEmpty()
    is TdApi.MessageAnimation -> c.caption?.text.orEmpty()
    is TdApi.MessageDocument -> c.caption?.text.orEmpty()
    is TdApi.MessageAudio -> c.caption?.text.orEmpty()
    is TdApi.MessageVoiceNote -> c.caption?.text.orEmpty()
    else -> ""
}

fun copyToClipboard(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ZenChat", text))
    Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
}

/** [m] is the message itself, or the main one of an [album] (see albumMain), whose photos are shown as one grid. */
@Composable
fun Bubble(
    m: TdApi.Message,
    showSender: Boolean,
    replied: TdApi.Message?,
    settings: Settings,
    lastReadOutboxId: Long,
    actions: BubbleActions,
    flash: Boolean = false,
    /** Photos and avatars in full color (the media screen's "Цвет"). */
    vivid: Boolean = false,
    /** Oldest first. */
    album: List<TdApi.Message> = listOf(m),
) {
    var menu by remember { mutableStateOf(false) }
    // A forward shown with its content (not hidden in the settings) gets a "forwarded from" line like in Telegram.
    val forwardedFrom = if (m.forwardInfo != null && !app.zen.forwardHidden(m, settings)) store.forwardSource(m.forwardInfo) else null
    val failed = album.firstOrNull { it.sendingState is TdApi.MessageSendingStateFailed }
    // An album is sent when all of it is.
    val status = readStatus(failed ?: album.firstOrNull { it.sendingState != null } ?: album.last(), lastReadOutboxId)
    // My messages already read by the other side get a darker bubble than unread ones.
    val bg = when {
        album.any { it.containsUnreadMention } -> zen.mention
        m.isOutgoing && status == ReadStatus.Read -> zen.outRead
        m.isOutgoing -> zen.out
        else -> zen.inBubble
    }
    val flashBg = remember { Animatable(0f) }
    LaunchedEffect(flash) {
        if (flash) {
            flashBg.snapTo(1f)
            flashBg.animateTo(0f, androidx.compose.animation.core.tween(1600))
        }
    }
    // Swipe left to reply, like Telegram on phones.
    val swipe = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val limit = with(density) { 72.dp.toPx() }
    val maxWidth = (LocalConfiguration.current.screenWidthDp * 0.8f).dp
    Row(
        Modifier.fillMaxWidth()
            .background(zen.mention.copy(alpha = 0.7f * flashBg.value), RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .pointerInput(m.id) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Only a drag to the left is taken; one to the right goes on to the screen (closes the chat).
                    var dragged = 0f
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                        if (over < 0) {
                            change.consume()
                            dragged = over
                        }
                    } ?: return@awaitEachGesture
                    scope.launch { swipe.snapTo(dragged.coerceIn(-limit, 0f)) }
                    horizontalDrag(start.id) { change ->
                        dragged += change.positionChange().x
                        change.consume()
                        scope.launch { swipe.snapTo(dragged.coerceIn(-limit, 0f)) }
                    }
                    if (dragged <= -limit * 0.8f) actions.onReply(m, "")
                    scope.launch { swipe.animateTo(0f) }
                }
            }
            .offset { IntOffset(swipe.value.roundToInt(), 0) },
        horizontalArrangement = if (m.isOutgoing) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (showSender) {
            Avatar(store.senderId(m.senderId), store.senderName(m.senderId), store.senderPhoto(m.senderId), 32.dp, vivid = vivid, ring = Color.Transparent)
            Spacer(Modifier.width(6.dp))
        }
        Column(
            Modifier.widthIn(max = maxWidth).chip(bg, 14.dp)
                // One gesture, one menu: a long press anywhere on the message (photo, quote, ticks included) opens it.
                .longPressAnywhere { menu = true }
                .combinedClickableCompat(
                    onClick = {},
                    // Like a double click on the desktop: answer this message.
                    onDoubleClick = { actions.onReply(m, "") },
                )
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            if (showSender) Text(store.senderName(m.senderId), color = zen.accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            (m.replyTo as? TdApi.MessageReplyToMessage)?.let { r ->
                ReplyQuote(r, replied, settings, actions.onJumpTo)
            }
            if (forwardedFrom != null) ForwardedFrom(m, forwardedFrom, settings)
            if (album.size > 1) AlbumBody(album, settings, vivid) else Body(m, settings, actions, vivid)
            for (a in album) Reactions(a, actions)
            (failed?.sendingState as? TdApi.MessageSendingStateFailed)?.let { SendFailed(album, it, actions) }
            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                Text(messageTime(m.date) + if (m.editDate != 0) " · изм." else "", color = zen.muted, fontSize = 11.sp)
                if (status != null) {
                    Spacer(Modifier.width(3.dp))
                    TickIcon(status, zen.accent)
                }
            }
        }
    }
    if (menu) MessageMenu(m, album, actions) { menu = false }
}

@Composable
private fun ReplyQuote(r: TdApi.MessageReplyToMessage, replied: TdApi.Message?, settings: Settings, onJumpTo: ((Long) -> Unit)?) {
    Row(
        Modifier.padding(bottom = 4.dp).chip(zen.accent.copy(alpha = 0.1f), 6.dp)
            .clickable(enabled = onJumpTo != null) { onJumpTo?.invoke(r.messageId) },
    ) {
        Box(Modifier.width(3.dp).height(36.dp).background(zen.accent))
        Column(Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
            Text(if (replied != null) store.senderName(replied.senderId) else "Ответ", color = zen.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            val quote = r.quote?.text?.text
            Text(
                when {
                    !quote.isNullOrEmpty() -> "«$quote»"
                    replied != null -> app.zen.preview(replied, settings)
                    else -> "…"
                },
                color = zen.text, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ForwardedFrom(m: TdApi.Message, source: String, settings: Settings) {
    val key = forwardKey(m.forwardInfo)
    val scope = rememberCoroutineScope()
    Column(Modifier.padding(bottom = 2.dp)) {
        Text("Переслано из ${source.ifEmpty { "…" }}", color = zen.accent, fontSize = 13.sp)
        if (key.isNotEmpty()) {
            val blocked = isBlockedForward(m.forwardInfo, settings.blockedForwards)
            Text(
                if (blocked) "Вернуть" else "Не показывать больше",
                color = zen.muted, fontSize = 12.sp,
                modifier = Modifier.clickable {
                    if (blocked) app.settings.update { s -> s.copy(blockedForwards = s.blockedForwards.filter { it.key != key }) }
                    else scope.launch { blockForwardSource(m) }
                }.padding(vertical = 2.dp),
            )
        }
    }
}

/** "Don't show again": the forward's source goes to the blocklist, with its name (fetched if not loaded yet). */
private suspend fun blockForwardSource(m: TdApi.Message) {
    val key = forwardKey(m.forwardInfo)
    if (key.isEmpty()) return
    var name = store.forwardSource(m.forwardInfo)
    if (key.startsWith("chat:")) {
        val id = key.removePrefix("chat:").toLong()
        if (store.chat(id) == null) name = runCatching { store.send(TdApi.GetChat(id)).title }.getOrNull()?.ifEmpty { null } ?: name
    }
    app.settings.update { it.copy(blockedForwards = withBlocked(it.blockedForwards, de.danil.zenchat.core.BlockedSource(key, name))) }
}

@Composable
private fun Body(m: TdApi.Message, settings: Settings, actions: BubbleActions, vivid: Boolean) {
    val muted = mediaMuted(m.chatId, settings) && !vivid
    when (val body = app.zen.view(m, settings)) {
        is MessageBody.Text -> {
            if (isJumboEmoji(body.text)) Text(body.text, fontSize = 40.sp, lineHeight = 48.sp)
            else Formatted(body.text, body.entities)
            val content = m.content as? TdApi.MessageText
            // The thumbnail follows the zen rules for photos: hidden where photos are hidden, muted where muted.
            val showThumb = !(settings.zenHidePhotos && app.zen.mediaHidden(m, settings))
            val preview = content?.linkPreview?.takeIf { isYouTubeUrl(it.url) }
            // Telegram may give no preview (turned off by the sender, or not made): then the first video link gets one.
            val link = if (preview != null) preview.url else if (showThumb) remember(m) { youTubeLink(content?.text) } else null
            if (link != null) YouTubePreview(link, preview, showThumb, muted)
        }
        is MessageBody.Photo -> {
            Box {
                PhotoView(body.sizes, muted)
                body.sizes.lastOrNull()?.let { UploadBadge(m, it.photo) }
            }
            if (body.caption.isNotEmpty()) Formatted(body.caption, body.captionEntities, Modifier.padding(top = 4.dp))
        }
        is MessageBody.Sticker -> {
            val set = body.sticker.setId
            StickerView(body.sticker, onClick = if (set != 0L) ({ actions.onOpenSet(set) }) else null)
        }
        is MessageBody.Video -> {
            VideoView(body.video, muted)
            if (body.caption.isNotEmpty()) Formatted(body.caption, body.captionEntities, Modifier.padding(top = 4.dp))
        }
        is MessageBody.Animation -> {
            Box {
                AnimationView(body.animation)
                UploadBadge(m, body.animation.animation)
            }
            if (body.caption.isNotEmpty()) Formatted(body.caption, body.captionEntities, Modifier.padding(top = 4.dp))
        }
        is MessageBody.File -> {
            FileView(m, body.document)
            if (body.caption.isNotEmpty()) Formatted(body.caption, body.captionEntities, Modifier.padding(top = 4.dp))
        }
        is MessageBody.Placeholder -> {
            Text(body.label, color = zen.muted, fontSize = 15.sp)
            if (body.caption.isNotEmpty()) Formatted(body.caption, body.captionEntities)
        }
        is MessageBody.Forwarded -> Text(forwardNotice(body.source), color = zen.muted, fontSize = 15.sp)
    }
}

/** Photos and videos sent together: a grid like in Telegram, the captions under it. */
@Composable
private fun AlbumBody(album: List<TdApi.Message>, settings: Settings, vivid: Boolean) {
    val muted = mediaMuted(album[0].chatId, settings) && !vivid
    val bodies = album.map { it to app.zen.view(it, settings) }
    bodies.firstNotNullOfOrNull { it.second as? MessageBody.Forwarded }?.let {
        Text(forwardNotice(it.source), color = zen.muted, fontSize = 15.sp)
        return
    }
    val hidden = bodies.mapNotNull { (it.second as? MessageBody.Placeholder)?.label }
    if (hidden.isNotEmpty()) Text(hiddenAlbumLabel(hidden), color = zen.muted, fontSize = 15.sp)
    val tiles = bodies.filter { it.second is MessageBody.Photo || it.second is MessageBody.Video }
    val photos = tiles.mapNotNull { (it.second as? MessageBody.Photo)?.sizes }
    val ratios = tiles.map { (_, b) ->
        when (b) {
            is MessageBody.Photo -> b.sizes.lastOrNull().let { tileRatio(it?.width ?: 0, it?.height ?: 0) }
            is MessageBody.Video -> tileRatio(b.video.width, b.video.height)
            else -> 1f
        }
    }
    val width = 260.dp
    val gap = 2.dp
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        var from = 0
        for (n in mosaic(ratios)) {
            val row = from until from + n
            val height = (width - gap * (n - 1)) / row.sumOf { ratios[it].toDouble() }.toFloat()
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (i in row) {
                    val (m, b) = tiles[i]
                    val tile = DpSize(height * ratios[i], height)
                    if (b is MessageBody.Photo) Box {
                        PhotoView(b.sizes, muted, tile = tile, onOpen = { path ->
                            Overlays.photo = PhotoRequest(photos, photos.indexOfFirst { it === b.sizes }.coerceAtLeast(0), path, muted)
                        })
                        b.sizes.lastOrNull()?.let { UploadBadge(m, it.photo) }
                    }
                    if (b is MessageBody.Video) VideoView(b.video, muted, tile = tile)
                }
            }
            from += n
        }
    }
    for ((_, b) in bodies) {
        val (text, entities) = when (b) {
            is MessageBody.Photo -> b.caption to b.captionEntities
            is MessageBody.Video -> b.caption to b.captionEntities
            is MessageBody.Placeholder -> b.caption to b.captionEntities
            else -> "" to null
        }
        if (text.isNotEmpty()) Formatted(text, entities, Modifier.padding(top = 4.dp))
    }
}

/** What to send again: every refused message of the album. */
private fun failedIds(album: List<TdApi.Message>) =
    album.filter { it.sendingState is TdApi.MessageSendingStateFailed }.map { it.id }.sorted().toLongArray()

/** Under a message the server refused: why, and a button to try again (when TDLib says it may help). */
@Composable
private fun SendFailed(album: List<TdApi.Message>, state: TdApi.MessageSendingStateFailed, actions: BubbleActions) {
    val scope = rememberCoroutineScope()
    Column(Modifier.padding(top = 4.dp)) {
        Text("⚠ Не отправлено${state.error?.message?.let { ": $it" } ?: ""}", color = zen.error, fontSize = 13.sp)
        if (state.canRetry) {
            Text(
                "Отправить снова", color = zen.accent, fontSize = 13.sp,
                modifier = Modifier.clickable {
                    scope.launch {
                        runCatching { store.send(TdApi.ResendMessages(album[0].chatId, failedIds(album), null, 0)) }
                            .onFailure { actions.onError("Не отправлено: ${it.message}") }
                    }
                }.padding(vertical = 4.dp),
            )
        }
    }
}

// --- Reactions ---

/**
 * Runs in the app's scope, not the menu's: the menu closes (and the chips may vanish) before TDLib answers, and that
 * must not cancel the request.
 */
fun toggleReaction(m: TdApi.Message, type: TdApi.ReactionType, chosen: Boolean, actions: BubbleActions) {
    app.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
        try {
            if (chosen) store.send(TdApi.RemoveMessageReaction(m.chatId, m.id, type))
            else store.send(TdApi.AddMessageReaction(m.chatId, m.id, type, false, true))
            // TDLib normally sends updateMessageInteractionInfo by itself; re-reading makes sure it shows up.
            actions.onChanged(store.send(TdApi.GetMessage(m.chatId, m.id)))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            actions.onError("Реакция не ${if (chosen) "убрана" else "поставлена"}: ${e.message}")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Reactions(m: TdApi.Message, actions: BubbleActions) {
    val list = m.interactionInfo?.reactions?.reactions ?: return
    if (list.isEmpty()) return
    val scope = rememberCoroutineScope()
    var who by remember { mutableStateOf<TdApi.MessageReaction?>(null) }
    FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (r in list) {
            Text(
                "${reactionLabel(r.type)} ${r.totalCount}",
                color = if (r.isChosen) zen.onAccent else zen.text, fontSize = 14.sp,
                modifier = Modifier.chip(if (r.isChosen) zen.accent else zen.bg.copy(alpha = 0.6f), 12.dp)
                    .combinedClickableCompat(
                        onClick = { if (r.type !is TdApi.ReactionTypePaid) toggleReaction(m, r.type, r.isChosen, actions) },
                        // Like a right click on the desktop: who put it and when.
                        onLongClick = { who = r },
                    )
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
    who?.let { r -> ReactorsDialog(m, r) { who = null } }
}

/** Who put this reaction and when; without the full list (private chats, channels) only the recent senders. */
private suspend fun loadReactors(m: TdApi.Message, r: TdApi.MessageReaction): List<String> {
    val label = reactionLabel(r.type)
    if (m.interactionInfo?.reactions?.canGetAddedReactions == true) {
        val res = store.send(TdApi.GetMessageAddedReactions(m.chatId, m.id, r.type, "", 100))
        val lines = res.reactions.map { a -> "$label ${store.senderName(a.senderId)} — ${if (a.date != 0) dateTime(a.date) else "время скрыто"}" }.toMutableList()
        if (res.reactions.size < r.totalCount) lines += "…и ещё ${r.totalCount - res.reactions.size}"
        return lines.ifEmpty { listOf("Список недоступен") }
    }
    val recent = r.recentSenderIds ?: emptyArray()
    val lines = recent.map { "$label ${store.senderName(it)}" }.toMutableList()
    if (recent.size < r.totalCount) lines += "${if (recent.isNotEmpty()) "…и ещё" else "Всего"} ${r.totalCount - recent.size}"
    lines += "Telegram не сообщает время для этого чата"
    return lines
}

@Composable
private fun ReactorsDialog(m: TdApi.Message, r: TdApi.MessageReaction, onClose: () -> Unit) {
    var lines by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(r) {
        lines = try { loadReactors(m, r) } catch (e: Exception) { listOf("Не удалось узнать: ${e.message}") }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("${reactionLabel(r.type)} ${r.totalCount}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                (lines ?: listOf("Загрузка…")).forEach { Text(it, color = zen.text, modifier = Modifier.padding(vertical = 2.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
        containerColor = zen.bg,
    )
}

// --- Who read my message ---

class ReadLine(val text: String, val time: String? = null)

/** Who read my message and when: viewers in small groups (earliest first), the read time in private chats. */
suspend fun loadReadInfo(m: TdApi.Message): List<ReadLine> {
    val props = store.send(TdApi.GetMessageProperties(m.chatId, m.id))
    if (props.canGetViewers) {
        val r = store.send(TdApi.GetMessageViewers(m.chatId, m.id))
        if (r.viewers.isEmpty()) return listOf(ReadLine("Пока никто не прочитал"))
        return r.viewers.sortedBy { if (it.viewDate == 0) Int.MAX_VALUE else it.viewDate }
            .map { ReadLine(store.userName(it.userId), if (it.viewDate != 0) dateTime(it.viewDate) else "время скрыто") }
    }
    if (props.canGetReadDate) {
        return listOf(
            ReadLine(
                when (val r = store.send(TdApi.GetMessageReadDate(m.chatId, m.id))) {
                    is TdApi.MessageReadDateRead -> "Прочитано ${dateTime(r.readDate)}"
                    is TdApi.MessageReadDateUnread -> "Ещё не прочитано"
                    is TdApi.MessageReadDateTooOld -> "Сообщение слишком старое, время прочтения неизвестно"
                    is TdApi.MessageReadDateUserPrivacyRestricted -> "Собеседник скрывает время прочтения"
                    is TdApi.MessageReadDateMyPrivacyRestricted -> "Время прочтения скрыто: у вас скрыто время последнего входа"
                    else -> "Время прочтения неизвестно"
                },
            ),
        )
    }
    return listOf(ReadLine("Telegram не показывает, кто прочитал: в группе больше 100 участников или сообщению больше 7 дней"))
}

@Composable
fun ReadLines(lines: List<ReadLine>?) {
    if (lines == null) {
        Text("Загрузка…", color = zen.muted)
        return
    }
    for (l in lines) {
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Text(l.text, color = zen.text, modifier = Modifier.weight(1f))
            l.time?.let { Text(it, color = zen.muted, fontSize = 13.sp) }
        }
    }
}

// --- The message menu (long press: like the right click menu of the desktop app) ---

private data class Perms(
    val forward: Boolean, val edit: Boolean, val deleteAll: Boolean, val deleteSelf: Boolean, val pin: Boolean,
)

/**
 * Free emoji reactions this chat allows, then reply / quote / copy / forward / pin / edit / delete when Telegram
 * allows them, and who read my message in groups.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageMenu(m: TdApi.Message, album: List<TdApi.Message>, actions: BubbleActions, onClose: () -> Unit) {
    /** An album is deleted and forwarded as a whole. */
    val ids = album.map { it.id }.sorted().toLongArray()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var options by remember { mutableStateOf<List<TdApi.ReactionType>?>(null) }
    var perms by remember { mutableStateOf<Perms?>(null) }
    var step by remember { mutableStateOf("main") }
    var error by remember { mutableStateOf<String?>(null) }
    var selecting by remember { mutableStateOf(false) }
    val chat = store.chat(m.chatId)
    val isPrivate = chat?.kind == ChatKind.Private
    LaunchedEffect(m.id) {
        options = runCatching {
            store.send(TdApi.GetMessageAvailableReactions(m.chatId, m.id, 8)).topReactions
                .filter { !it.needsPremium && it.type is TdApi.ReactionTypeEmoji }.map { it.type }.take(16)
        }.getOrDefault(emptyList())
        perms = runCatching {
            store.send(TdApi.GetMessageProperties(m.chatId, m.id)).let {
                Perms(it.canBeForwarded, it.canBeEdited, it.canBeDeletedForAllUsers, it.canBeDeletedOnlyForSelf, it.canBePinned)
            }
        }.getOrElse {
            error = "Не удалось узнать, что можно сделать с сообщением: ${it.message}"
            Perms(forward = true, edit = false, deleteAll = false, deleteSelf = false, pin = false)
        }
    }
    fun run(block: suspend () -> Unit) = scope.launch {
        try {
            block()
            onClose()
        } catch (e: Exception) {
            error = e.message
        }
    }
    val text = messageText(m)
    val chosen = m.interactionInfo?.reactions?.reactions ?: emptyArray()
    // Opened fully and scrollable: on a small screen the last items (edit, delete) must stay reachable.
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = zen.bg) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                when {
                    options == null -> Text("…", color = zen.muted, modifier = Modifier.padding(8.dp))
                    options!!.isEmpty() -> Text("Реакции недоступны", color = zen.muted, modifier = Modifier.padding(8.dp))
                    else -> for (t in options!!) {
                        val isChosen = chosen.any { it.isChosen && sameReaction(it.type, t) }
                        Box(
                            Modifier.size(46.dp).chip(if (isChosen) zen.out else Color.Transparent, 23.dp)
                                .clickable { toggleReaction(m, t, isChosen, actions); onClose() },
                            contentAlignment = Alignment.Center,
                        ) { Text(reactionLabel(t), fontSize = 26.sp) }
                    }
                }
            }
            HorizontalDivider(color = zen.line, modifier = Modifier.padding(vertical = 6.dp))
            when (step) {
                "pin" -> {
                    MenuHint("Закрепить сообщение")
                    if (isPrivate) {
                        MenuItem("Для меня и собеседника") { run { store.send(TdApi.PinChatMessage(m.chatId, m.id, false, false)) } }
                        MenuItem("Только для меня") { run { store.send(TdApi.PinChatMessage(m.chatId, m.id, false, true)) } }
                    } else {
                        MenuItem("Закрепить и уведомить всех") { run { store.send(TdApi.PinChatMessage(m.chatId, m.id, false, false)) } }
                        MenuItem("Закрепить без уведомления") { run { store.send(TdApi.PinChatMessage(m.chatId, m.id, true, false)) } }
                    }
                    MenuItem("Отмена") { step = "main" }
                }
                "delete" -> {
                    MenuHint(if (album.size > 1) "Удалить альбом (${album.size})?" else "Удалить сообщение?")
                    if (perms?.deleteAll == true) MenuItem("Удалить у всех", danger = true) { run { store.send(TdApi.DeleteMessages(m.chatId, ids, true)) } }
                    if (perms?.deleteSelf == true) MenuItem("Удалить только у меня", danger = true) { run { store.send(TdApi.DeleteMessages(m.chatId, ids, false)) } }
                    MenuItem("Отмена") { step = "main" }
                }
                else -> {
                    if (failedIds(album).isNotEmpty()) MenuItem("↻ Отправить снова") {
                        run { store.send(TdApi.ResendMessages(m.chatId, failedIds(album), null, 0)) }
                    }
                    MenuItem("↩ Ответить") { onClose(); actions.onReply(m, "") }
                    // My own messages: edit and delete right at the top.
                    if (perms?.edit == true) MenuItem("✎ Редактировать") { onClose(); actions.onEdit(m) }
                    if (perms != null && (perms!!.deleteAll || perms!!.deleteSelf)) MenuItem("🗑 Удалить", danger = true) { step = "delete" }
                    if (text.isNotEmpty()) {
                        MenuItem("⧉ Копировать текст") { copyToClipboard(context, text); onClose() }
                        // On a phone the text is selected in a window: then it can be quoted or copied.
                        MenuItem("❝ Выделить: цитировать или копировать") { selecting = true }
                    }
                    if (perms?.forward == true) MenuItem("↪ Переслать") { onClose(); actions.onForward(album) }
                    if (perms?.pin == true && !m.isPinned) MenuItem("📌 Закрепить") { step = "pin" }
                    if (perms?.pin == true && m.isPinned) MenuItem("📌 Открепить") { run { store.send(TdApi.UnpinChatMessage(m.chatId, m.id)) } }
                    if (perms == null) MenuHint("…")
                }
            }
            error?.let { Text(it, color = zen.error, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
            // Who read it (groups) or when (private chats): here, in the same menu.
            if (m.isOutgoing && chat?.kind != ChatKind.Channel && m.sendingState == null) {
                HorizontalDivider(color = zen.line, modifier = Modifier.padding(vertical = 6.dp))
                var lines by remember { mutableStateOf<List<ReadLine>?>(null) }
                LaunchedEffect(m.id) {
                    lines = try { loadReadInfo(m) } catch (e: Exception) { listOf(ReadLine("Не удалось узнать: ${e.message}")) }
                }
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text("Прочитали", color = zen.muted, fontSize = 13.sp)
                    ReadLines(lines)
                }
            }
        }
    }
    if (selecting) SelectTextDialog(text, onQuote = { q -> selecting = false; onClose(); actions.onReply(m, q) }, onClose = { selecting = false })
}

@Composable
fun MenuItem(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(
        label, color = if (danger) zen.error else zen.text, fontSize = 16.sp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 13.dp),
    )
}

@Composable
private fun MenuHint(label: String) = Text(label, color = zen.muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))

/** Select a piece of the text: quote it in a reply (Telegram's "Цитировать") or copy it. */
@Composable
private fun SelectTextDialog(text: String, onQuote: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var value by remember { mutableStateOf(TextFieldValue(text, TextRange(0, text.length))) }
    val selected = value.text.substring(value.selection.min, value.selection.max).trim()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Выделите часть текста") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                BasicTextField(
                    value, { value = it.copy(text = text) }, readOnly = true,
                    textStyle = TextStyle(color = zen.text, fontSize = 16.sp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Row {
                TextButton(enabled = selected.isNotEmpty(), onClick = { copyToClipboard(context, selected); onClose() }) { Text("Копировать") }
                TextButton(enabled = selected.isNotEmpty() && text.contains(selected), onClick = { onQuote(selected) }) { Text("Цитировать") }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
        containerColor = zen.bg,
    )
}

/** The quote of a reply for TDLib: the text and where it is in the answered message. */
fun inputQuote(m: TdApi.Message, quote: String): TdApi.InputTextQuote? {
    val position = messageText(m).indexOf(quote)
    if (position < 0) return null
    return TdApi.InputTextQuote().apply {
        text = TdApi.FormattedText(quote, emptyArray())
        this.position = position
    }
}

/**
 * Long press seen before the children: a photo, a quote or a sticker inside the bubble keeps its tap, but a long
 * press on it opens the message menu like anywhere else (and the tap that ends it is swallowed).
 */
fun Modifier.longPressAnywhere(onLongPress: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            }
            true
        }
        if (released == null) {
            onLongPress()
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }
}
