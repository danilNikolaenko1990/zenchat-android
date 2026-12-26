package de.danil.zenchat.core

import org.drinkless.tdlib.TdApi

/** Identifies where a forward comes from, or "" when unknown. */
fun forwardKey(forwardInfo: TdApi.MessageForwardInfo?): String = when (val o = forwardInfo?.origin) {
    is TdApi.MessageOriginChannel -> "chat:${o.chatId}"
    is TdApi.MessageOriginChat -> "chat:${o.senderChatId}"
    is TdApi.MessageOriginUser -> "user:${o.senderUserId}"
    is TdApi.MessageOriginHiddenUser -> if (o.senderName.isNullOrEmpty()) "" else "name:${o.senderName}"
    else -> ""
}

fun isBlockedForward(forwardInfo: TdApi.MessageForwardInfo?, blocked: List<BlockedSource>): Boolean {
    if (forwardInfo == null || blocked.isEmpty()) return false
    val key = forwardKey(forwardInfo)
    return key.isNotEmpty() && blocked.any { it.key == key }
}

/** The list with the source added (once). */
fun withBlocked(blocked: List<BlockedSource>, source: BlockedSource): List<BlockedSource> =
    if (blocked.any { it.key == source.key }) blocked else blocked + source

/** What the zen rules need to know about chats and me (the store answers it). */
interface ZenContext {
    val myUserId: Long
    /** The other person of a private chat, 0 for groups, channels and unknown chats. */
    fun privateUserOf(chatId: Long): Long
    fun forwardSource(forwardInfo: TdApi.MessageForwardInfo?): String
}

/**
 * Zen rules of ZenChat (zen/view.ts): what is hidden where. Media are hidden for messages from contacts chosen in
 * the settings, my own messages in the private chat with such a contact, and any message in a chosen group.
 */
class ZenView(private val ctx: ZenContext) {

    fun mediaHidden(m: TdApi.Message, s: Settings) = chosenFor(m, s.hideMediaFromUserIds, s.hideMediaInChatIds)

    /**
     * Whether a forward is hidden behind "↪ репост (source)": the same rule with its own lists of contacts and
     * groups, and always when its source is blocked ("don't show again"), in every chat.
     */
    fun forwardHidden(m: TdApi.Message, s: Settings) = m.forwardInfo != null &&
        (isBlockedForward(m.forwardInfo, s.blockedForwards) || chosenFor(m, s.hideForwardsFromUserIds, s.hideForwardsInChatIds))

    /** Whether YouTube previews are behind a "Показать превью" button: the same rule with its own lists. */
    fun previewHidden(m: TdApi.Message, s: Settings) = chosenFor(m, s.hidePreviewsFromUserIds, s.hidePreviewsInChatIds)

    private fun chosenFor(m: TdApi.Message, userIds: List<Long>, chatIds: List<Long>): Boolean {
        if (m.chatId in chatIds) return true
        val sender = (m.senderId as? TdApi.MessageSenderUser)?.userId ?: 0L
        if (sender == 0L) return false
        if (sender in userIds) return true
        return sender == ctx.myUserId && isChosenChat(m.chatId, userIds, chatIds)
    }

    private fun isChosenChat(chatId: Long, userIds: List<Long>, chatIds: List<Long>): Boolean {
        if (chatId in chatIds) return true
        val user = ctx.privateUserOf(chatId)
        return user != 0L && user in userIds
    }

    /** Renders a message with the user's zen settings and the forward's source name. */
    fun view(m: TdApi.Message, s: Settings): MessageBody {
        val hideMedia = mediaHidden(m, s)
        val hideForward = forwardHidden(m, s)
        return render(
            m.forwardInfo, m.content,
            RenderOptions(
                zen = hideForward,
                showForwards = !hideForward,
                hidePhotos = hideMedia && s.zenHidePhotos,
                hideVideos = hideMedia && s.zenHideVideos,
                hideStickers = hideMedia && s.zenHideStickers,
                hidePreviews = previewHidden(m, s),
                forwardSource = if (m.forwardInfo != null) ctx.forwardSource(m.forwardInfo) else "",
            ),
        )
    }

    fun preview(m: TdApi.Message, s: Settings) = previewBody(view(m, s))
}

/** Nothing is hidden anywhere: the app behaves like Telegram. */
fun nothingHidden(s: Settings) = s.hideMediaFromUserIds.isEmpty() && s.hideMediaInChatIds.isEmpty() &&
    s.hideForwardsFromUserIds.isEmpty() && s.hideForwardsInChatIds.isEmpty() &&
    s.hidePreviewsFromUserIds.isEmpty() && s.hidePreviewsInChatIds.isEmpty() && s.blockedForwards.isEmpty()

/** Photos of a chat are muted (grayish): in the app's muted color mode, and always in the groups chosen for it. */
fun mediaMuted(chatId: Long, s: Settings) = s.contrast == Contrast.Soft || chatId in s.muteMediaInChatIds

/** Settings for the media screen: everything is shown there, whatever zen hides in the chat itself. */
fun showEverything(s: Settings, includeIgnored: Boolean) = s.copy(
    hideMediaFromUserIds = emptyList(),
    hideMediaInChatIds = emptyList(),
    hideForwardsFromUserIds = emptyList(),
    hideForwardsInChatIds = emptyList(),
    hidePreviewsFromUserIds = emptyList(),
    hidePreviewsInChatIds = emptyList(),
    blockedForwards = if (includeIgnored) emptyList() else s.blockedForwards,
)
