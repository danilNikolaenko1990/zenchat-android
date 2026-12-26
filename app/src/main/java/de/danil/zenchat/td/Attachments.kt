package de.danil.zenchat.td

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import de.danil.zenchat.core.MAX_PHOTO_SIDE
import de.danil.zenchat.core.MAX_UPLOAD_BYTES
import de.danil.zenchat.core.SendAs
import de.danil.zenchat.core.albums
import de.danil.zenchat.core.captionIndex
import de.danil.zenchat.core.fitInside
import de.danil.zenchat.core.isImageMime
import de.danil.zenchat.core.needsReencode
import de.danil.zenchat.core.sendAs
import de.danil.zenchat.core.splitText
import de.danil.zenchat.core.uploadName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** A picture or a file picked on the phone, as the app it comes from describes it. */
data class Attachment(
    val uri: Uri, val name: String, /** 0 if unknown. */ val size: Long, val mime: String,
    /** The folder with our own copy of something pasted, deleted once it is sent. */
    val pasted: File? = null,
) {
    val isImage get() = isImageMime(mime)
}

suspend fun readAttachment(context: Context, uri: Uri): Attachment = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    var name: String? = null
    var size = 0L
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                name = c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { c.getString(it) }
                size = c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { c.getLong(it) } ?: 0
            }
        }
    }
    val types = MimeTypeMap.getSingleton()
    val given = runCatching { resolver.getType(uri) }.getOrNull()
    val mime = given?.takeIf { it != "application/octet-stream" }
        ?: types.getMimeTypeFromExtension(name.orEmpty().substringAfterLast('.', "").lowercase())
        ?: "application/octet-stream"
    val ext = types.getExtensionFromMimeType(mime)?.let { ".$it" }.orEmpty()
    Attachment(uri, uploadName(name, (if (isImageMime(mime)) "image" else "file") + ext), size, mime)
}

/**
 * Something from the clipboard or the keyboard. It is copied at once: the right to read it ends as soon as something
 * else is copied, or the keyboard lets go of it.
 */
suspend fun keepPasted(context: Context, uri: Uri): Attachment {
    val a = readAttachment(context, uri)
    return withContext(Dispatchers.IO) {
        val folder = File(Uploads.dir(context), UUID.randomUUID().toString()).apply { mkdirs() }
        try {
            val file = File(folder, a.name)
            copy(context, a, file, MAX_UPLOAD_BYTES * 2)
            // Not every app says what it has copied: look into the file.
            val mime = if (a.isImage) a.mime else BitmapFactory.Options().apply { inJustDecodeBounds = true }
                .also { BitmapFactory.decodeFile(file.path, it) }.outMimeType ?: a.mime
            a.copy(uri = Uri.fromFile(file), size = file.length(), mime = mime, pasted = folder)
        } catch (e: Exception) {
            folder.deleteRecursively()
            throw e
        }
    }
}

/** What happened: how many of the files went to Telegram, and what is wrong with the others. */
class SendResult(val sent: Int, val errors: List<String>, /** The chats that got nothing. */ val failed: List<Long> = emptyList())

/**
 * Sends picked files like Telegram does: pictures as compressed photos in albums, or — [asFiles], and everything that
 * isn't a picture — as files, byte for byte. The caption goes with the first album, which is also the reply.
 * For several chats the files are prepared once, and TDLib uploads them once.
 */
suspend fun TelegramStore.sendAttachments(
    context: Context, chatIds: List<Long>, items: List<Attachment>, asFiles: Boolean,
    caption: TdApi.FormattedText? = null, reply: Long = 0, quote: TdApi.InputTextQuote? = null,
): SendResult {
    val errors = mutableListOf<String>()
    val limit = if (user(myUserId)?.isPremium == true) MAX_UPLOAD_BYTES * 2 else MAX_UPLOAD_BYTES
    val prepared = withContext(Dispatchers.IO) {
        Uploads.clean(context, everything = false)
        items.mapNotNull { a ->
            try {
                prepare(context, a, asFiles, limit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) { // a huge picture may also run out of memory
                errors += "${a.name}: ${e.message ?: e.javaClass.simpleName}"
                null
            } finally {
                a.pasted?.deleteRecursively()
            }
        }
    }
    val albums = albums(prepared) { it.kind }
    val taken = HashSet<File>()
    val failed = mutableListOf<Long>()
    var sent = 0
    for (chatId in chatIds) {
        val before = sent
        albums.forEachIndexed { i, album ->
            val captionAt = if (i == 0) captionIndex(album.size, album[0].kind) else -1
            val contents = album.mapIndexed { n, p -> p.content(if (n == captionAt) caption else null) }
            val replyId = if (i == 0) reply else 0
            try {
                val messages = if (contents.size == 1) listOf(send(sendMessage(chatId, contents[0], replyId, quote)))
                else send(TdApi.SendMessageAlbum().apply {
                    this.chatId = chatId
                    replyTo = replyTo(replyId, quote)
                    inputMessageContents = contents.toTypedArray()
                }).messages.toList()
                messages.zip(album).forEach { (m, p) -> if (m != null) Uploads.sending(chatId, m.id, p.folder) }
                album.mapTo(taken) { it.folder }
                sent += album.size
            } catch (e: TdException) {
                errors += if (chatIds.size > 1) inChat(chatId, e) else e.message.orEmpty()
            }
        }
        if (sent == before) failed += chatId
    }
    prepared.forEach { if (it.folder !in taken) Uploads.drop(it.folder) }
    return SendResult(sent, errors.distinct(), failed)
}

private fun TelegramStore.inChat(chatId: Long, e: Exception) = "${chat(chatId)?.title ?: userName(chatId)}: ${e.message}"

/**
 * A private chat has the id of its user. With a contact never written to there is no chat yet: it is made here, on
 * this side only, before anything is sent to it.
 */
suspend fun TelegramStore.ensureChat(id: Long) {
    if (chat(id) == null && id > 0) send(TdApi.CreatePrivateChat(id, false))
}

/** A limit Telegram has told TDLib about, or its usual value. */
suspend fun TelegramStore.limit(name: String, usual: Int): Int =
    runCatching { (send(TdApi.GetOption(name)) as? TdApi.OptionValueInteger)?.value }.getOrNull()?.toInt() ?: usual

/**
 * Sends what another app has shared to several chats: the files with [text] as their caption, or just the text. Too
 * long for a caption, it goes after the files; too long for a message, in several ones.
 */
suspend fun TelegramStore.share(context: Context, chatIds: List<Long>, items: List<Attachment>, asFiles: Boolean, text: String): SendResult {
    val errors = mutableListOf<String>()
    val failed = mutableListOf<Long>()
    for (id in chatIds) {
        try {
            ensureChat(id)
        } catch (e: TdException) {
            errors += inChat(id, e)
            failed += id
        }
    }
    var sent = 0
    var caption: TdApi.FormattedText? = null
    if (items.isNotEmpty() && failed.size < chatIds.size) {
        val fits = text.codePointCount(0, text.length) <= limit("message_caption_length_max", 1024)
        if (fits && text.isNotEmpty()) caption = TdApi.FormattedText(text, emptyArray())
        val result = sendAttachments(context, chatIds - failed.toSet(), items, asFiles, caption)
        errors += result.errors
        failed += result.failed
        sent += result.sent
    }
    if (caption == null && text.isNotEmpty()) {
        val parts = splitText(text, limit("message_text_length_max", 4096))
        for (id in chatIds - failed.toSet()) {
            try {
                for (part in parts) {
                    send(sendMessage(id, TdApi.InputMessageText().apply { this.text = TdApi.FormattedText(part, emptyArray()) }))
                    sent++
                }
            } catch (e: TdException) {
                errors += inChat(id, e)
                if (items.isEmpty()) failed += id
            }
        }
    }
    return SendResult(sent, errors.distinct(), failed)
}

private class Prepared(
    val folder: File, val kind: SendAs, val path: String, val width: Int, val height: Int, val thumbnail: TdApi.InputThumbnail? = null,
) {

    fun content(text: TdApi.FormattedText?): TdApi.InputMessageContent {
        val input = TdApi.InputFileLocal(path)
        return when (kind) {
            SendAs.Photo -> TdApi.InputMessagePhoto().apply {
                photo = TdApi.InputPhoto().apply {
                    photo = input
                    addedStickerFileIds = IntArray(0)
                    width = this@Prepared.width
                    height = this@Prepared.height
                }
                caption = text
            }
            SendAs.Animation -> TdApi.InputMessageAnimation().apply {
                animation = TdApi.InputAnimation().apply {
                    animation = input
                    addedStickerFileIds = IntArray(0)
                    width = this@Prepared.width
                    height = this@Prepared.height
                }
                caption = text
            }
            SendAs.File -> TdApi.InputMessageDocument().apply {
                document = TdApi.InputDocument(input, this@Prepared.thumbnail, true)
                caption = text
            }
        }
    }
}

/**
 * TDLib uploads from a path, so each picked file is copied to a folder of its own (names may repeat) in the cache.
 * Once it is sent, the copy only saves downloading it again.
 */
object Uploads {
    private const val DAY_MS = 24 * 3600_000L
    private val startedAt = System.currentTimeMillis()
    /** Folders of files not sent yet; those of messages TDLib is sending, by the chat and the message's temporary id. */
    private val waiting: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val byMessage = ConcurrentHashMap<Pair<Long, Long>, String>()

    fun dir(context: Context) = File(context.cacheDir, "uploads")

    fun create(context: Context): File {
        val name = UUID.randomUUID().toString()
        waiting += name
        return File(dir(context), name).apply { mkdirs() }
    }

    fun sending(chatId: Long, messageId: Long, folder: File) {
        waiting += folder.name
        byMessage[chatId to messageId] = folder.name
    }

    /** The message was sent or deleted; a refused one keeps its file, to be sent again. Other chats may still need it. */
    fun done(chatId: Long, messageId: Long) {
        val folder = byMessage.remove(chatId to messageId) ?: return
        if (!byMessage.containsValue(folder)) waiting -= folder
    }

    fun drop(folder: File) {
        waiting -= folder.name
        folder.deleteRecursively()
    }

    /**
     * Deletes copies older than a day, or with [everything] all that are not needed any more. Recent ones made before
     * the app was last started stay: their messages may still be waiting for the network.
     */
    fun clean(context: Context, everything: Boolean) {
        val now = System.currentTimeMillis()
        dir(context).listFiles()?.filter { f ->
            f.name !in waiting && (now - f.lastModified() > DAY_MS || (everything && f.lastModified() >= startedAt))
        }?.forEach { it.deleteRecursively() }
    }
}

private fun prepare(context: Context, a: Attachment, asFile: Boolean, limit: Long): Prepared {
    val dir = Uploads.create(context)
    try {
        val file = File(dir, a.name)
        copy(context, a, file, limit)
        if (file.length() == 0L) throw IOException("файл пустой")
        if (!a.isImage) return Prepared(dir, SendAs.File, file.path, 0, 0)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        // The type found in the file itself: a name or a gallery may call a WebP picture ".jpg".
        val type = bounds.outMimeType ?: a.mime
        return when (val kind = sendAs(type, w, h, asFile)) {
            SendAs.File -> Prepared(dir, kind, file.path, w, h, thumbnail(file, dir))
            SendAs.Animation -> Prepared(dir, kind, file.path, w, h)
            SendAs.Photo -> {
                if (!needsReencode(type, file.length(), w, h, isRotated(file))) return Prepared(dir, kind, file.path, w, h)
                val jpeg = File(dir, "photo-${UUID.randomUUID()}.jpg")
                val (tw, th) = saveJpeg(file, jpeg, MAX_PHOTO_SIDE, 90)
                file.delete()
                Prepared(dir, kind, jpeg.path, tw, th)
            }
        }
    } catch (e: Throwable) {
        Uploads.drop(dir)
        throw e
    }
}

/** In small pieces: a file can be bigger than the memory. */
private fun copy(context: Context, a: Attachment, to: File, limit: Long) {
    fun tooBig(): Nothing = throw IOException("больше ${limit / 1_048_576_000} ГБ, Telegram такие не принимает")
    if (a.size > limit) tooBig()
    val input = context.contentResolver.openInputStream(a.uri) ?: throw IOException("файл не прочитан")
    input.use { from ->
        to.outputStream().use { out ->
            val buffer = ByteArray(256 * 1024)
            var total = 0L
            while (true) {
                val n = from.read(buffer)
                if (n < 0) break
                total += n
                if (total > limit) tooBig()
                out.write(buffer, 0, n)
            }
        }
    }
}

private fun isRotated(file: File) = runCatching {
    val o = ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    o != ExifInterface.ORIENTATION_NORMAL && o != ExifInterface.ORIENTATION_UNDEFINED
}.getOrDefault(false)

/** Saves the picture as a JPEG of at most [side] px, turned the way it was shot; returns its size. */
private fun saveJpeg(from: File, to: File, side: Int, quality: Int): Pair<Int, Int> {
    val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(from)) { d, info, _ ->
        val (w, h) = fitInside(info.size.width, info.size.height, side)
        d.setTargetSize(w, h)
        d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    val bitmap = if (!decoded.hasAlpha()) decoded else {
        // JPEG has no transparency.
        Bitmap.createBitmap(decoded.width, decoded.height, Bitmap.Config.ARGB_8888).also {
            Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(decoded, 0f, 0f, null) }
        }
    }
    to.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    return bitmap.width to bitmap.height
}

/** A small preview for a picture sent as a file: other people see it before downloading, like in Telegram. */
private fun thumbnail(file: File, dir: File): TdApi.InputThumbnail? = runCatching {
    val to = File(File(dir, "thumb").apply { mkdirs() }, "thumb.jpg")
    val (w, h) = saveJpeg(file, to, 320, 80)
    TdApi.InputThumbnail(TdApi.InputFileLocal(to.path), w, h)
}.getOrNull()
