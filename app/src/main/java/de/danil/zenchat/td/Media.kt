package de.danil.zenchat.td

import org.drinkless.tdlib.TdApi
import java.io.File

/** Downloads a TDLib file if needed; returns its local path, or null when it can't be had. */
suspend fun TelegramStore.download(file: TdApi.File?, priority: Int = 1): String? {
    if (file == null) return null
    if (file.local?.isDownloadingCompleted == true && !file.local.path.isNullOrEmpty() && File(file.local.path).exists())
        return file.local.path
    return runCatching { send(TdApi.DownloadFile(file.id, priority, 0, 0, true)) }.getOrNull()
        ?.local?.takeIf { it.isDownloadingCompleted && !it.path.isNullOrEmpty() }?.path
}

fun replyTo(messageId: Long, quote: TdApi.InputTextQuote? = null): TdApi.InputMessageReplyTo? =
    if (messageId != 0L) TdApi.InputMessageReplyToMessage().apply { this.messageId = messageId; this.quote = quote } else null

fun sendMessage(chatId: Long, content: TdApi.InputMessageContent, reply: Long = 0, quote: TdApi.InputTextQuote? = null) =
    TdApi.SendMessage().apply {
        this.chatId = chatId
        replyTo = replyTo(reply, quote)
        inputMessageContent = content
    }

/** Sends a sticker (optionally as a reply) and puts it into "recent", like Telegram does. */
suspend fun TelegramStore.sendSticker(chatId: Long, sticker: TdApi.Sticker, reply: Long = 0) {
    send(sendMessage(chatId, TdApi.InputMessageSticker().apply {
        this.sticker = TdApi.InputSticker().apply {
            this.sticker = TdApi.InputFileId(sticker.sticker.id)
            width = sticker.width
            height = sticker.height
        }
        emoji = sticker.emoji.orEmpty()
    }, reply))
}
