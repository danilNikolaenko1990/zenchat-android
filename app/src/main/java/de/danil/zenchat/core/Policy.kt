package de.danil.zenchat.core

enum class ChatKind { Private, Group, Channel }

enum class NotifyChannel { Private, Group }

/** Decides whether an incoming message deserves a notification, and which sound it gets. */
object NotificationPolicy {
    /** Messages older than this (e.g. delivered after a long offline period) never ring. */
    const val MAX_AGE_SECONDS = 6 * 60 * 60L

    fun decide(
        kind: ChatKind,
        isOutgoing: Boolean,
        mentionsMe: Boolean,
        chatMuted: Boolean,
        chatIsOpen: Boolean,
        messageAgeSeconds: Long,
        settings: Settings,
        /** A channel whose posts the user chose to be notified about. */
        channelNotify: Boolean = false,
    ): NotifyChannel? {
        if (isOutgoing || chatIsOpen || messageAgeSeconds > MAX_AGE_SECONDS) return null
        return when (kind) {
            // Silent unless turned on for this channel in its menu.
            ChatKind.Channel -> if (channelNotify) NotifyChannel.Group else null
            ChatKind.Private -> if (settings.notifyPrivate && !chatMuted) NotifyChannel.Private else null
            // A mention or a reply to me rings even in a muted group: that's the point of the app.
            ChatKind.Group -> when (settings.groupNotifyMode) {
                GroupNotifyMode.Off -> null
                GroupNotifyMode.Mentions -> if (mentionsMe) NotifyChannel.Group else null
                GroupNotifyMode.All -> if (mentionsMe || !chatMuted) NotifyChannel.Group else null
            }
        }
    }
}

/**
 * With the filter on, only private chats with contacts (and Saved Messages) and the chosen groups are shown.
 * [isContact] gets the other person's user id.
 */
fun isChatVisible(
    kind: ChatKind,
    chatId: Long,
    userId: Long,
    settings: Settings,
    isContact: (Long) -> Boolean,
): Boolean {
    if (!settings.filterChats) return true
    if (kind == ChatKind.Private) return userId != 0L && isContact(userId)
    return chatId in settings.visibleGroupIds
}

/**
 * Whether a message in the chat's list was really seen: at least half of it, or [enough] pixels of a tall one, is
 * inside the visible area 0..[end]. A strip peeking out at the edge doesn't count.
 */
fun isSeen(offset: Int, size: Int, end: Int, enough: Int): Boolean {
    val visible = minOf(offset + size, end) - maxOf(offset, 0)
    return visible > 0 && visible >= minOf(size / 2, enough)
}
