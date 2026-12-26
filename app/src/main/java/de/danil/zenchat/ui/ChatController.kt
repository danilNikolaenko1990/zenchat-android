package de.danil.zenchat.ui

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.danil.zenchat.core.albumRows
import de.danil.zenchat.td.TdException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** How many of the newest messages of a chat stay in memory once the user is back at the bottom. */
const val KEEP_MESSAGES = 200

/**
 * Loaded history of one chat, newest first, kept in sync with TDLib updates (useChat in ChatView.tsx).
 * [beforeNewest] is called just before another message becomes the newest one, with the old and the new list, so
 * the screen can decide whether to follow it.
 */
class ChatController(
    val chatId: Long,
    private val scope: CoroutineScope,
    private val beforeNewest: (newest: TdApi.Message, before: List<TdApi.Message>, after: List<TdApi.Message>) -> Unit,
) {

    var messages by mutableStateOf<List<TdApi.Message>>(emptyList())
        private set
    /** What the list shows, newest first: a message, or an album (see albumRows). */
    val rows by derivedStateOf { albumRows(messages) }
    /** Answered messages by id, for the quotes over replies. */
    val replied = mutableStateMapOf<Long, TdApi.Message>()
    private var reachedStart = false
    private var loading: Deferred<Unit>? = null
    private var opened = false
    private val jobs = mutableListOf<Job>()

    fun start() {
        store.openChatId = chatId
        setOpened(app.active.value)
        jobs += scope.launch {
            app.active.collect { active -> setOpened(active) }
        }
        jobs += scope.launch { store.updates.collect(::onUpdate) }
    }

    /**
     * Loads the newest messages, and on to the oldest unread one: its id, or null when everything is read. Telegram
     * marks as read everything up to a viewed message, so a chat has to open there and not at the bottom.
     */
    suspend fun loadToFirstUnread(maxBatches: Int = 60): Long? {
        val chat = runCatching { store.send(TdApi.GetChat(chatId)) }.getOrNull()
        loadOlder()
        if (chat == null || chat.unreadCount == 0) return null
        fun unread() = messages.filter { !it.isOutgoing && it.id > chat.lastReadInboxMessageId }
        var batches = 0
        while (!reachedStart && batches++ < maxBatches) {
            val oldest = messages.lastOrNull()?.id ?: break
            if (oldest <= chat.lastReadInboxMessageId || unread().size >= chat.unreadCount) break
            loadOlder(50)
            if (messages.lastOrNull()?.id == oldest) break
        }
        return unread().lastOrNull()?.id
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        if (store.openChatId == chatId) store.openChatId = 0
        setOpened(false)
    }

    private fun setOpened(open: Boolean) {
        if (open == opened) return
        opened = open
        store.post(if (open) TdApi.OpenChat(chatId) else TdApi.CloseChat(chatId))
    }

    /** Every change goes through here: ids stay unique (the list's keys), whatever order updates arrive in. */
    private fun change(change: (List<TdApi.Message>) -> List<TdApi.Message>) {
        val next = change(messages).distinctBy { it.id }
        val newest = next.firstOrNull()
        if (newest != null && newest.id != messages.firstOrNull()?.id) beforeNewest(newest, messages, next)
        messages = next
    }

    /** Reports messages the user has really seen on the screen (and, for Telegram, everything older) as read. */
    fun markViewed(ids: Collection<Long>) {
        if (ids.isNotEmpty()) store.post(TdApi.ViewMessages(chatId, ids.toLongArray(), TdApi.MessageSourceChatHistory(), true))
    }

    private fun fetchReplied(list: List<TdApi.Message>) {
        for (m in list) {
            val r = m.replyTo as? TdApi.MessageReplyToMessage ?: continue
            if (r.chatId != chatId || r.messageId == 0L) continue
            val id = r.messageId
            val local = messages.firstOrNull { it.id == id }
            if (local != null) replied[id] = local
            else scope.launch { runCatching { store.send(TdApi.GetMessage(chatId, id)) }.getOrNull()?.let { replied[id] = it } }
        }
    }

    /** TDLib may return fewer messages than asked, so this repeats until [minCount]. */
    suspend fun loadOlder(minCount: Int = 30) {
        loading?.let { return it.await() }
        val job = scope.async {
            var added = 0
            var attempt = 0
            while (attempt < 5 && added < minCount && !reachedStart) {
                attempt++
                val from = messages.lastOrNull()?.id ?: 0L
                val batch = try {
                    store.send(TdApi.GetChatHistory(chatId, from, 0, 50, false)).messages.toList()
                } catch (e: Exception) {
                    break
                }
                val known = messages.mapTo(HashSet()) { it.id }
                val fresh = batch.filter { it.id !in known }
                if (fresh.isEmpty()) {
                    reachedStart = true
                    break
                }
                change { (it + fresh).sortedByDescending { m -> m.id } }
                added += fresh.size
                fetchReplied(fresh)
            }
        }
        loading = job
        try {
            job.await()
        } finally {
            loading = null
        }
    }

    /** Loads older history until the message is in the list (up to a few thousand messages back). */
    suspend fun ensureLoaded(target: Long, maxBatches: Int = 60): Long? {
        repeat(maxBatches) {
            if (messages.any { it.id == target }) return target
            if (reachedStart) return null
            loadOlder(50)
        }
        return if (messages.any { it.id == target }) target else null
    }

    /** The oldest unread mention / reply to me, or the oldest message with new reactions, loaded into the list. */
    suspend fun findOldestUnread(filter: TdApi.SearchMessagesFilter): Long? {
        val found = try {
            store.send(TdApi.SearchChatMessages().apply {
                chatId = this@ChatController.chatId
                query = ""
                fromMessageId = 0
                offset = 0
                limit = 50
                this.filter = filter
            }).messages
        } catch (e: TdException) {
            return null
        }
        if (found.isEmpty()) return null
        return ensureLoaded(found.minOf { it.id })
    }

    /**
     * Keeps only the newest messages in memory (called when the user is back at the bottom): history scrolled
     * through earlier is dropped and loaded again from TDLib's local database if needed.
     */
    fun trimTo(keep: Int) {
        if (messages.size <= keep || loading != null) return
        change { it.take(keep) }
        reachedStart = false
        val kept = messages.mapNotNullTo(HashSet()) { (it.replyTo as? TdApi.MessageReplyToMessage)?.messageId }
        replied.keys.retainAll(kept)
    }

    /** A message changed by an action here (a reaction): show it at once, even if TDLib's update is missed. */
    fun replace(fresh: TdApi.Message) = change { list -> list.map { if (it.id == fresh.id) fresh else it } }

    private fun refresh(id: Long) = scope.launch {
        runCatching { store.send(TdApi.GetMessage(chatId, id)) }.getOrNull()?.let(::replace)
    }

    private fun onUpdate(u: TdApi.Object) {
        when (u) {
            is TdApi.UpdateNewMessage -> {
                val m = u.message
                if (m.chatId != chatId) return
                change { list -> if (list.any { it.id == m.id }) list else listOf(m) + list }
                fetchReplied(listOf(m))
            }
            // Sent, or refused (the message then shows "не отправлено" instead of the clock forever).
            is TdApi.UpdateMessageSendSucceeded -> sent(u.message, u.oldMessageId)
            is TdApi.UpdateMessageSendFailed -> sent(u.message, u.oldMessageId)
            is TdApi.UpdateDeleteMessages -> if (u.chatId == chatId && u.isPermanent) {
                val ids = u.messageIds.toHashSet()
                change { list -> list.filter { it.id !in ids } }
            }
            is TdApi.UpdateMessageIsPinned -> if (u.chatId == chatId) change { list ->
                list.map { if (it.id == u.messageId) copyOf(it).apply { isPinned = u.isPinned } else it }
            }
            is TdApi.UpdateMessageInteractionInfo -> if (u.chatId == chatId) change { list ->
                list.map { if (it.id == u.messageId) copyOf(it).apply { interactionInfo = u.interactionInfo } else it }
            }
            is TdApi.UpdateMessageContent -> if (u.chatId == chatId) refresh(u.messageId)
            is TdApi.UpdateMessageEdited -> if (u.chatId == chatId) refresh(u.messageId)
        }
    }

    private fun sent(m: TdApi.Message, oldId: Long) {
        if (m.chatId != chatId) return
        // The final id may already be in the list (history loaded meanwhile): keep one copy, the fresh one.
        change { list -> list.filter { it.id != m.id }.map { if (it.id == oldId) m else it }.sortedByDescending { it.id } }
    }
}

/** A shallow copy, so Compose sees a new object (TDLib's messages are mutable Java objects). */
fun copyOf(m: TdApi.Message): TdApi.Message = TdApi.Message().also { c ->
    for (f in TdApi.Message::class.java.fields) {
        if (!java.lang.reflect.Modifier.isStatic(f.modifiers)) f.set(c, f.get(m))
    }
}
