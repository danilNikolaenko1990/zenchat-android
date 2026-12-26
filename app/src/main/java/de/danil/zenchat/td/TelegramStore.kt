package de.danil.zenchat.td

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import de.danil.zenchat.core.ChatActionEntry
import de.danil.zenchat.core.ChatKind
import de.danil.zenchat.core.Settings
import de.danil.zenchat.core.ZenContext
import de.danil.zenchat.core.isChatVisible
import de.danil.zenchat.core.typingText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class ChatSummary(
    val id: Long,
    val title: String,
    val kind: ChatKind,
    /** The other person in a private or secret chat, 0 otherwise. */
    val userId: Long,
    val lastMessage: TdApi.Message?,
    val order: Long,
    val isPinned: Boolean,
    val unreadCount: Int,
    val unreadMentionCount: Int,
    /** Reactions to my messages I haven't seen yet. */
    val unreadReactionCount: Int,
    val muteFor: Int,
    val useDefaultMute: Boolean,
    /** Outgoing messages up to this id were read by the other side (✓✓). */
    val lastReadOutboxMessageId: Long,
    /** Small chat photo (the avatar), if any. */
    val photo: TdApi.File?,
)

/**
 * App-wide TDLib state derived from updates: authorization, chat list, users, typing, online statuses.
 * Same model as ZenChat Desktop's store.ts. Updates arrive on the TDLib thread; the published lists are
 * rebuilt at most every 100 ms (a login brings hundreds of updates at once).
 */
class TelegramStore(private val context: Context, private val scope: CoroutineScope) : ZenContext {

    val auth = MutableStateFlow<TdApi.AuthorizationState?>(null)
    val authError = MutableStateFlow<String?>(null)
    val connection = MutableStateFlow<TdApi.ConnectionState?>(null)
    val chats = MutableStateFlow<List<ChatSummary>>(emptyList())
    /** "Аня" / "записывает голосовое"… per chat id, only for chats where someone is doing something. */
    val typing = MutableStateFlow<Map<Long, String>>(emptyMap())
    /** Online / last seen status per user id. */
    val statuses = MutableStateFlow<Map<Long, TdApi.UserStatus>>(emptyMap())
    /** Bumped when user data changes (names, photos), so views re-read them. */
    val usersVersion = MutableStateFlow(0)

    private val _updates = MutableSharedFlow<TdApi.Object>(extraBufferCapacity = 4096, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Raw updates for views that follow a single chat. */
    val updates: SharedFlow<TdApi.Object> = _updates

    private val chatMap = ConcurrentHashMap<Long, ChatSummary>()
    private val users = ConcurrentHashMap<Long, TdApi.User>()
    private val scopeMute = ConcurrentHashMap<ChatKind, Int>()

    @Volatile override var myUserId: Long = 0
        private set

    /** Chat currently on screen (0 = none). */
    @Volatile var openChatId: Long = 0

    /** Called on the TDLib thread. */
    var onNewIncomingMessage: ((TdApi.Message, ChatSummary) -> Unit)? = null
    var onChatRead: ((chatId: Long, unread: Int) -> Unit)? = null

    private var credentials: Credentials? = null
    private var shuttingDown = false

    lateinit var client: TdClient
        private set
    val started get() = ::client.isInitialized

    /** Starts TDLib once credentials exist. */
    fun start(creds: Credentials) {
        if (started) return
        credentials = creds
        client = TdClient(::handle)
    }

    // --- Queries for the UI ---

    fun chat(id: Long): ChatSummary? = chatMap[id]
    fun user(userId: Long): TdApi.User? = users[userId]
    fun isContact(userId: Long) = users[userId]?.isContact ?: false

    /** Whether the chat passes the contacts / chosen groups filter from the settings. */
    fun isVisible(chat: ChatSummary, settings: Settings) =
        isChatVisible(chat.kind, chat.id, chat.userId, settings) { it == myUserId || isContact(it) }

    fun isMuted(chat: ChatSummary): Boolean = (if (chat.useDefaultMute) scopeMute[chat.kind] ?: 0 else chat.muteFor) > 0

    /** Everyone in my contacts that TDLib has told us about. */
    fun contacts(): List<TdApi.User> = users.values.filter { it.isContact }

    fun userName(userId: Long): String {
        val u = users[userId] ?: return "Пользователь"
        return listOf(u.firstName, u.lastName).filter { !it.isNullOrBlank() }.joinToString(" ").ifBlank { "Удалённый аккаунт" }
    }

    fun username(userId: Long): String? = users[userId]?.usernames?.activeUsernames?.firstOrNull()

    /** Where a forwarded message comes from: channel / chat title or the original author's name. */
    override fun forwardSource(forwardInfo: TdApi.MessageForwardInfo?): String = when (val o = forwardInfo?.origin) {
        is TdApi.MessageOriginChannel -> chatMap[o.chatId]?.title ?: "канал"
        is TdApi.MessageOriginChat -> chatMap[o.senderChatId]?.title ?: "чат"
        is TdApi.MessageOriginUser -> userName(o.senderUserId)
        is TdApi.MessageOriginHiddenUser -> o.senderName.ifEmpty { "скрытый пользователь" }
        else -> ""
    }

    override fun privateUserOf(chatId: Long): Long = chatMap[chatId]?.takeIf { it.kind == ChatKind.Private }?.userId ?: 0L

    /** Avatar file of a message sender: the user's photo, or the chat's for messages sent on behalf of a chat. */
    fun senderPhoto(sender: TdApi.MessageSender?): TdApi.File? = when (sender) {
        is TdApi.MessageSenderUser -> users[sender.userId]?.profilePhoto?.small
        is TdApi.MessageSenderChat -> chatMap[sender.chatId]?.photo
        else -> null
    }

    fun senderName(sender: TdApi.MessageSender?): String = when (sender) {
        is TdApi.MessageSenderUser -> userName(sender.userId)
        is TdApi.MessageSenderChat -> chatMap[sender.chatId]?.title ?: "Чат"
        else -> ""
    }

    fun senderId(sender: TdApi.MessageSender?): Long = when (sender) {
        is TdApi.MessageSenderUser -> sender.userId
        is TdApi.MessageSenderChat -> sender.chatId
        else -> 0
    }

    // --- Requests ---

    suspend fun <R : TdApi.Object> send(f: TdApi.Function<R>): R = client.send(f)
    fun post(f: TdApi.Function<*>) { if (started) client.post(f) }

    private fun authRequest(f: TdApi.Function<TdApi.Ok>) {
        authError.value = null
        scope.launch {
            try {
                client.send(f)
            } catch (e: TdException) {
                authError.value = e.message
            }
        }
    }

    fun sendPhone(phone: String) = authRequest(TdApi.SetAuthenticationPhoneNumber(phone, null))
    fun sendCode(code: String) = authRequest(TdApi.CheckAuthenticationCode(code))
    fun sendPassword(password: String) = authRequest(TdApi.CheckAuthenticationPassword(password))
    fun logOut() = post(TdApi.LogOut())

    private fun loadAllChats() = scope.launch {
        // loadChats answers with error 404 once the whole main list is loaded.
        repeat(20) {
            try {
                client.send(TdApi.LoadChats(TdApi.ChatListMain(), 100))
            } catch (e: Exception) {
                return@launch
            }
        }
    }

    // --- Updates (TDLib thread) ---

    private fun handle(u: TdApi.Object) {
        if (handleUpdate(u)) schedulePublish()
        _updates.tryEmit(u)
    }

    /** Returns true if the chat list changed. */
    private fun handleUpdate(u: TdApi.Object): Boolean {
        when (u) {
            is TdApi.UpdateAuthorizationState -> {
                val s = u.authorizationState
                auth.value = s
                when (s) {
                    is TdApi.AuthorizationStateWaitTdlibParameters -> sendParameters()
                    is TdApi.AuthorizationStateReady -> loadAllChats()
                    is TdApi.AuthorizationStateClosed -> {
                        chatMap.clear()
                        users.clear()
                        statuses.value = emptyMap()
                        if (!shuttingDown) client.recreate()
                        return true
                    }
                }
                return false
            }
            is TdApi.UpdateConnectionState -> connection.value = u.state
            is TdApi.UpdateOption -> if (u.name == "my_id") myUserId = (u.value as? TdApi.OptionValueInteger)?.value ?: 0
            is TdApi.UpdateUser -> {
                val before = users[u.user.id]
                users[u.user.id] = u.user
                u.user.status?.let { setStatus(u.user.id, it) }
                usersVersion.value++
                // Contact status decides whether the chat is shown, so the list must be redrawn.
                return before?.isContact != u.user.isContact && chatMap.values.any { it.userId == u.user.id }
            }
            is TdApi.UpdateUserStatus -> setStatus(u.userId, u.status)
            is TdApi.UpdateNewChat -> {
                val c = u.chat
                val kind = when (val t = c.type) {
                    is TdApi.ChatTypePrivate, is TdApi.ChatTypeSecret -> ChatKind.Private
                    is TdApi.ChatTypeSupergroup -> if (t.isChannel) ChatKind.Channel else ChatKind.Group
                    else -> ChatKind.Group
                }
                val userId = when (val t = c.type) {
                    is TdApi.ChatTypePrivate -> t.userId
                    is TdApi.ChatTypeSecret -> t.userId
                    else -> 0L
                }
                val main = mainPosition(c.positions)
                chatMap[c.id] = ChatSummary(
                    id = c.id, title = c.title, kind = kind, userId = userId, lastMessage = c.lastMessage,
                    order = main?.order ?: 0, isPinned = main?.isPinned ?: false,
                    unreadCount = c.unreadCount, unreadMentionCount = c.unreadMentionCount,
                    unreadReactionCount = c.unreadReactionCount,
                    muteFor = c.notificationSettings.muteFor, useDefaultMute = c.notificationSettings.useDefaultMuteFor,
                    lastReadOutboxMessageId = c.lastReadOutboxMessageId, photo = c.photo?.small,
                )
                return true
            }
            is TdApi.UpdateChatPhoto -> return modify(u.chatId) { it.copy(photo = u.photo?.small) }
            is TdApi.UpdateChatTitle -> return modify(u.chatId) { it.copy(title = u.title) }
            is TdApi.UpdateChatPosition -> {
                if (u.position.list !is TdApi.ChatListMain) return false
                return modify(u.chatId) { it.copy(order = u.position.order, isPinned = u.position.isPinned) }
            }
            is TdApi.UpdateChatLastMessage -> {
                val main = mainPosition(u.positions)
                return modify(u.chatId) {
                    it.copy(lastMessage = u.lastMessage, order = main?.order ?: it.order, isPinned = main?.isPinned ?: it.isPinned)
                }
            }
            is TdApi.UpdateChatReadInbox -> {
                onChatRead?.invoke(u.chatId, u.unreadCount)
                return modify(u.chatId) { it.copy(unreadCount = u.unreadCount) }
            }
            is TdApi.UpdateChatReadOutbox -> return modify(u.chatId) { it.copy(lastReadOutboxMessageId = u.lastReadOutboxMessageId) }
            is TdApi.UpdateChatAction -> onChatAction(u.chatId, u.senderId, u.action)
            is TdApi.UpdateChatUnreadReactionCount -> return modify(u.chatId) { it.copy(unreadReactionCount = u.unreadReactionCount) }
            is TdApi.UpdateMessageUnreadReactions -> return modify(u.chatId) { it.copy(unreadReactionCount = u.unreadReactionCount) }
            is TdApi.UpdateChatUnreadMentionCount -> return modify(u.chatId) { it.copy(unreadMentionCount = u.unreadMentionCount) }
            is TdApi.UpdateMessageMentionRead -> return modify(u.chatId) { it.copy(unreadMentionCount = u.unreadMentionCount) }
            is TdApi.UpdateChatNotificationSettings -> return modify(u.chatId) {
                it.copy(muteFor = u.notificationSettings.muteFor, useDefaultMute = u.notificationSettings.useDefaultMuteFor)
            }
            is TdApi.UpdateScopeNotificationSettings -> {
                val kind = when (u.scope) {
                    is TdApi.NotificationSettingsScopePrivateChats -> ChatKind.Private
                    is TdApi.NotificationSettingsScopeGroupChats -> ChatKind.Group
                    else -> ChatKind.Channel
                }
                scopeMute[kind] = u.notificationSettings.muteFor
            }
            is TdApi.UpdateNewMessage -> {
                val m = u.message
                val chat = chatMap[m.chatId]
                if (!m.isOutgoing && chat != null) onNewIncomingMessage?.invoke(m, chat)
            }
            is TdApi.UpdateMessageSendSucceeded -> Uploads.done(u.message.chatId, u.oldMessageId)
            is TdApi.UpdateDeleteMessages -> if (u.isPermanent) u.messageIds.forEach { Uploads.done(u.chatId, it) }
        }
        return false
    }

    private fun sendParameters() {
        val creds = credentials ?: return
        val dir = File(context.filesDir, "tdlib")
        client.post(TdApi.SetTdlibParameters().apply {
            useTestDc = false
            databaseDirectory = dir.absolutePath
            filesDirectory = File(dir, "files").absolutePath
            databaseEncryptionKey = ByteArray(0)
            useFileDatabase = true
            useChatInfoDatabase = true
            useMessageDatabase = true
            useSecretChats = false
            apiId = creds.apiId
            apiHash = creds.apiHash
            systemLanguageCode = "ru"
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"
            systemVersion = "Android ${Build.VERSION.RELEASE}"
            applicationVersion = de.danil.zenchat.BuildConfig.VERSION_NAME
        })
    }

    private fun modify(chatId: Long, change: (ChatSummary) -> ChatSummary): Boolean {
        val c = chatMap[chatId] ?: return false
        chatMap[chatId] = change(c)
        return true
    }

    // --- Publishing, coalesced ---

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var publishScheduled = false

    private fun schedulePublish() {
        if (publishScheduled) return
        publishScheduled = true
        main.postDelayed({
            publishScheduled = false
            chats.value = chatMap.values.filter { it.order != 0L }.sortedByDescending { it.order }
        }, 100)
    }

    private val pendingStatuses = ConcurrentHashMap<Long, TdApi.UserStatus>()
    @Volatile private var statusScheduled = false

    private fun setStatus(userId: Long, status: TdApi.UserStatus) {
        pendingStatuses[userId] = status
        if (statusScheduled) return
        statusScheduled = true
        main.postDelayed({
            statusScheduled = false
            val next = statuses.value.toMutableMap()
            val keys = pendingStatuses.keys.toList()
            for (k in keys) pendingStatuses.remove(k)?.let { next[k] = it }
            statuses.value = next
        }, 200)
    }

    // --- Typing and other chat actions ---

    private class Action(val sender: TdApi.MessageSender, val action: TdApi.ChatAction, val until: Long)

    /** chatId -> sender key -> what they do and until when (TDLib repeats actions every few seconds). */
    private val actions = ConcurrentHashMap<Long, MutableMap<String, Action>>()
    private val expire = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            var changed = false
            for ((chatId, inChat) in actions) {
                synchronized(inChat) {
                    if (inChat.values.removeAll { it.until < now }) changed = true
                    if (inChat.isEmpty()) actions.remove(chatId)
                }
            }
            if (changed) publishTyping()
            if (actions.isNotEmpty()) main.postDelayed(this, 1000)
        }
    }

    private fun onChatAction(chatId: Long, sender: TdApi.MessageSender, action: TdApi.ChatAction) {
        val key = when (sender) {
            is TdApi.MessageSenderUser -> "u${sender.userId}"
            is TdApi.MessageSenderChat -> "c${sender.chatId}"
            else -> "?"
        }
        val inChat = actions.getOrPut(chatId) { LinkedHashMap() }
        synchronized(inChat) {
            if (action is TdApi.ChatActionCancel) inChat.remove(key)
            else inChat[key] = Action(sender, action, System.currentTimeMillis() + 6000)
            if (inChat.isEmpty()) actions.remove(chatId)
        }
        main.post {
            publishTyping()
            main.removeCallbacks(expire)
            if (actions.isNotEmpty()) main.postDelayed(expire, 1000)
        }
    }

    private fun publishTyping() {
        val out = HashMap<Long, String>()
        for ((chatId, inChat) in actions) {
            val entries = synchronized(inChat) { inChat.values.map { ChatActionEntry(senderName(it.sender), it.action) } }
            typingText(entries, chatMap[chatId]?.kind == ChatKind.Private)?.let { out[chatId] = it }
        }
        typing.value = out
    }

    private fun mainPosition(positions: Array<TdApi.ChatPosition>?) = positions?.firstOrNull { it.list is TdApi.ChatListMain }
}
