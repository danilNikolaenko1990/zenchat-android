package de.danil.zenchat.core

import java.util.Locale
import kotlin.math.roundToInt

// Rules for sending pictures and files, the same as Telegram's.

/** Telegram's limit for an album. */
const val MAX_ALBUM = 10

/** Biggest file Telegram takes, in bytes; twice as much with Premium. */
const val MAX_UPLOAD_BYTES = 2_097_152_000L

/** Telegram refuses photos stretched more than this; such pictures can only go as files. */
private const val MAX_PHOTO_RATIO = 20

enum class SendAs { Photo, Animation, File }

/** Image formats Android can show (SVG is left out: it's a document, not a picture, for our purposes). */
fun isImageMime(mime: String?) = !mime.isNullOrEmpty() && mime.startsWith("image/") && mime != "image/svg+xml"

/** How a picked file goes: pictures as (compressed) photos, GIFs as animations, unless the user wants the files. */
fun sendAs(mime: String, width: Int, height: Int, asFile: Boolean): SendAs = when {
    asFile || !isImageMime(mime) || width <= 0 || height <= 0 -> SendAs.File
    mime == "image/gif" -> SendAs.Animation
    maxOf(width, height) > minOf(width, height).toLong() * MAX_PHOTO_RATIO -> SendAs.File
    else -> SendAs.Photo
}

/**
 * Splits what is sent into messages and albums, keeping the order: neighboring photos go together, files too (an
 * album can't mix them), at most [MAX_ALBUM] in each; a GIF is always a message of its own.
 */
fun <T> albums(items: List<T>, kind: (T) -> SendAs): List<List<T>> {
    val out = mutableListOf<MutableList<T>>()
    for (item in items) {
        val last = out.lastOrNull()
        val k = kind(item)
        if (last != null && k != SendAs.Animation && last.size < MAX_ALBUM && kind(last[0]) == k) last += item
        else out += mutableListOf(item)
    }
    return out
}

/** Which message of an album carries the caption: the first photo, but the last file — as Telegram does. */
fun captionIndex(size: Int, kind: SendAs) = if (kind == SendAs.File) size - 1 else 0

/** Width and height scaled down to at most [side], keeping proportions; smaller ones stay as they are. */
fun fitInside(width: Int, height: Int, side: Int): Pair<Int, Int> {
    val k = minOf(1.0, side.toDouble() / maxOf(width, height, 1))
    return maxOf(1, (width * k).roundToInt()) to maxOf(1, (height * k).roundToInt())
}

/**
 * A safe name for the copy of a picked file: the name comes from another app, so folders in it are dropped, and a
 * very long one is cut in the middle, keeping its extension.
 */
fun uploadName(name: String?, fallback: String): String {
    val base = name.orEmpty().substringAfterLast('/').substringAfterLast('\\').filterNot { it.isISOControl() }.trim()
    if (base.isEmpty() || base.all { it == '.' }) return fallback
    if (base.length <= 100) return base
    val ext = base.substringAfterLast('.', "").take(10)
    val stem = base.take(100 - ext.length).trimEnd { it.isHighSurrogate() }
    return if (ext.isEmpty()) stem else "$stem.$ext"
}

/** The text another app shares: over a link goes the title of its page, as Telegram does. */
fun sharedText(text: String?, subject: String?): String {
    val t = text.orEmpty().trim()
    val s = subject.orEmpty().trim()
    val link = t.startsWith("http://") || t.startsWith("https://")
    return if (t.isEmpty()) s else if (link && s.isNotEmpty() && s !in t) "$s\n$t" else t
}

/** A text longer than Telegram takes in one message ([max] characters), cut at a line break or a space if possible. */
fun splitText(text: String, max: Int): List<String> {
    val parts = mutableListOf<String>()
    var rest = text.trim()
    while (rest.codePointCount(0, rest.length) > max) {
        val end = rest.offsetByCodePoints(0, max)
        val head = rest.substring(0, end)
        // Not too early: a break near the start would leave a tiny message.
        val cut = listOf('\n', ' ').map(head::lastIndexOf).firstOrNull { it > end / 2 } ?: end
        parts += rest.substring(0, cut).trimEnd()
        rest = rest.substring(cut).trimStart()
    }
    if (rest.isNotEmpty()) parts += rest
    return parts
}

/** "512 Б", "340 КБ", "4,2 МБ", "1,3 ГБ"; "" when unknown. */
fun fileSizeText(bytes: Long): String {
    if (bytes <= 0) return ""
    if (bytes < 1024) return "$bytes Б"
    var v = bytes / 1024.0
    var unit = 0
    val units = listOf("КБ", "МБ", "ГБ")
    while (v >= 1000 && unit < units.size - 1) {
        v /= 1024
        unit++
    }
    val number = if (unit == 0 || v >= 100) v.roundToInt().toString() else String.format(Locale.ROOT, "%.1f", v).removeSuffix(".0").replace('.', ',')
    return "$number ${units[unit]}"
}

/** "3 фото", "2 файла" for the title of the sending screen. */
fun attachmentsTitle(count: Int, photos: Boolean): String = when {
    photos && count == 1 -> "Отправить фото"
    count == 1 -> "Отправить файл"
    photos -> "Отправить $count фото"
    else -> "Отправить $count ${plural(count.toLong(), "файл", "файла", "файлов")}"
}
