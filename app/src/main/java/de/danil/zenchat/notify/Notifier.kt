package de.danil.zenchat.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import de.danil.zenchat.R
import de.danil.zenchat.core.ChatKind
import de.danil.zenchat.core.NotificationPolicy
import de.danil.zenchat.core.NotifyChannel
import de.danil.zenchat.data.SettingsStore
import de.danil.zenchat.td.TelegramStore
import de.danil.zenchat.ui.MainActivity
import org.drinkless.tdlib.TdApi

/** A notification sound: its title and URI ("" = silent). */
data class Sound(val title: String, val uri: String)

/**
 * Wires TDLib's new messages to Android notifications (notifier.ts). Sounds are the system's notification sounds,
 * one for private chats and one for groups, played by the app itself, so they can be changed at any time.
 * Notifications come while the app is running.
 */
class Notifier(
    private val context: Context,
    private val store: TelegramStore,
    private val settings: SettingsStore,
    private val zenPreview: (TdApi.Message) -> String,
    private val isActive: () -> Boolean,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun setup() {
        // Channels of the previous version (sounds fixed in the channel, a background service).
        listOf("private_messages", "group_mentions", "service").forEach { manager.deleteNotificationChannel(it) }
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_PRIVATE, "Личные чаты", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_GROUP, "Группы и каналы", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) },
        )
        ensureSounds()
        store.onNewIncomingMessage = ::onMessage
        store.onChatRead = { chatId, unread -> if (unread == 0) manager.cancel(chatId.toString(), 0) }
    }

    private fun onMessage(message: TdApi.Message, chat: de.danil.zenchat.td.ChatSummary) {
        val s = settings.value
        // A channel chosen for notifications rings even when the chat filter hides it.
        // With channels turned off in the settings they never ring.
        if (chat.kind == ChatKind.Channel && !s.showChannels) return
        val channelNotify = chat.kind == ChatKind.Channel && chat.id in s.notifyChannelIds
        if (!channelNotify && !store.isVisible(chat, s)) return
        val channel = NotificationPolicy.decide(
            kind = chat.kind,
            isOutgoing = message.isOutgoing,
            mentionsMe = message.containsUnreadMention,
            chatMuted = store.isMuted(chat),
            chatIsOpen = store.openChatId == chat.id && isActive(),
            messageAgeSeconds = System.currentTimeMillis() / 1000 - message.date,
            settings = s,
            channelNotify = channelNotify,
        ) ?: return
        val text = zenPreview(message)
        val body = if (chat.kind == ChatKind.Private) text else "${store.senderName(message.senderId)}: $text"
        val open = PendingIntent.getActivity(
            context, chat.id.hashCode(),
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_CHAT_ID, chat.id)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, if (channel == NotifyChannel.Private) CHANNEL_PRIVATE else CHANNEL_GROUP)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(chat.title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setSilent(true)
            .setWhen(message.date * 1000L)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .build()
        runCatching { manager.notify(chat.id.toString(), 0, n) }
        play(if (channel == NotifyChannel.Private) s.privateSound else s.groupSound)
    }

    fun cancel(chatId: Long) = manager.cancel(chatId.toString(), 0)

    /** The system's notification sounds. */
    fun sounds(): List<Sound> {
        val rm = RingtoneManager(context).apply { setType(RingtoneManager.TYPE_NOTIFICATION) }
        val out = mutableListOf<Sound>()
        runCatching {
            val c = rm.cursor
            while (c.moveToNext()) {
                val title = c.getString(RingtoneManager.TITLE_COLUMN_INDEX)
                val uri = rm.getRingtoneUri(c.position).toString()
                out += Sound(title, uri)
            }
        }
        return out
    }

    private var lastPlayed = 0L

    fun play(uri: String) {
        if (uri.isEmpty() || uri == "auto") return
        val now = System.currentTimeMillis()
        if (now - lastPlayed < 700) return // a burst of messages rings once
        lastPlayed = now
        runCatching {
            RingtoneManager.getRingtone(context, Uri.parse(uri))?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                play()
            }
        }
    }

    /** First start: the system's default sound for private chats, another one for groups (like Glass / Ping). */
    private fun ensureSounds() {
        val s = settings.value
        if (s.privateSound != "auto" && s.groupSound != "auto") return
        val list = sounds()
        val default = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_NOTIFICATION)?.toString()
            ?: list.firstOrNull()?.uri.orEmpty()
        val other = list.firstOrNull { it.uri != default }?.uri ?: default
        settings.update {
            it.copy(
                privateSound = if (it.privateSound == "auto") default else it.privateSound,
                groupSound = if (it.groupSound == "auto") other else it.groupSound,
            )
        }
    }

    companion object {
        const val CHANNEL_PRIVATE = "private_v2"
        const val CHANNEL_GROUP = "group_v2"
    }
}
