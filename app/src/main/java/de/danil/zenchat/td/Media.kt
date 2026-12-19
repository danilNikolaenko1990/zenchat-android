package de.danil.zenchat.td

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import de.danil.zenchat.core.MAX_PHOTO_SIDE
import de.danil.zenchat.core.needsReencode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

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

/**
 * Like the desktop app: a picture in an odd format (HEIC, WebP…) or a very big one is sent as a JPEG of at most
 * 2560 px, so it uploads fast and the server takes it as a photo; GIFs go as animations, to keep them moving.
 */
suspend fun TelegramStore.sendImage(context: Context, chatId: Long, uri: Uri, reply: Long) {
    val prepared = withContext(Dispatchers.IO) { prepareImage(context, uri) }
    val input = TdApi.InputFileLocal(prepared.path)
    val content: TdApi.InputMessageContent = if (prepared.gif) {
        TdApi.InputMessageAnimation().apply {
            animation = TdApi.InputAnimation().apply {
                animation = input
                addedStickerFileIds = IntArray(0)
                width = prepared.width
                height = prepared.height
            }
        }
    } else {
        TdApi.InputMessagePhoto().apply {
            photo = TdApi.InputPhoto().apply {
                photo = input
                addedStickerFileIds = IntArray(0)
                width = prepared.width
                height = prepared.height
            }
        }
    }
    send(sendMessage(chatId, content, reply))
}

private class Prepared(val path: String, val width: Int, val height: Int, val gif: Boolean)

private fun prepareImage(context: Context, uri: Uri): Prepared {
    val resolver = context.contentResolver
    val type = resolver.getType(uri) ?: "image/jpeg"
    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: error("файл не прочитан")
    val dir = File(context.cacheDir, "uploads").apply { mkdirs() }
    // Old uploads are not needed once sent; keep the folder small.
    dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L }?.forEach { it.delete() }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val w = bounds.outWidth.coerceAtLeast(0)
    val h = bounds.outHeight.coerceAtLeast(0)
    val ext = when (type) {
        "image/gif" -> "gif"
        "image/png" -> "png"
        else -> "jpg"
    }
    if (!needsReencode(type, bytes.size.toLong(), w, h) || w == 0 || h == 0) {
        val f = File(dir, "${UUID.randomUUID()}.$ext").apply { writeBytes(bytes) }
        return Prepared(f.absolutePath, w, h, type == "image/gif")
    }
    val scale = minOf(1.0, MAX_PHOTO_SIDE.toDouble() / maxOf(w, h))
    val sample = generateSequence(1) { it * 2 }.takeWhile { maxOf(w, h) / (it * 2) >= MAX_PHOTO_SIDE }.lastOrNull() ?: 1
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: error("картинка не распознана")
    val tw = maxOf(1, (w * scale).roundToInt())
    val th = maxOf(1, (h * scale).roundToInt())
    val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
    Canvas(out).apply {
        drawColor(Color.WHITE) // JPEG has no transparency
        drawBitmap(Bitmap.createScaledBitmap(decoded, tw, th, true), 0f, 0f, null)
    }
    val f = File(dir, "${UUID.randomUUID()}.jpg")
    f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    return Prepared(f.absolutePath, tw, th, false)
}
