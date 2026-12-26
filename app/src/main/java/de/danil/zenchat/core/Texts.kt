package de.danil.zenchat.core

import org.drinkless.tdlib.TdApi
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// --- Mentions (zen/mentions.ts) ---

data class MentionQuery(val start: Int, val query: String)

private val MENTION_AT_CARET = Regex("(^|\\s)@([\\p{L}\\p{N}_]*)$")

/** The "@query" being typed right before the caret, if any (after start of text or whitespace). */
fun mentionQuery(text: String, caret: Int): MentionQuery? {
    val m = MENTION_AT_CARET.find(text.substring(0, caret.coerceIn(0, text.length))) ?: return null
    val q = m.groupValues[2]
    return MentionQuery(caret - q.length - 1, q)
}

data class Inserted(val text: String, val caret: Int)

/** Replaces "@query" (from [start] to the caret) with the mention and a space. */
fun insertMention(text: String, start: Int, caret: Int, mention: String): Inserted {
    val insert = "$mention "
    return Inserted(text.substring(0, start) + insert + text.substring(caret), start + insert.length)
}

/** How a person is mentioned in the composer: @username, or a markdown link for people without one. */
fun mentionMarkup(userId: Long, name: String, username: String?): String {
    if (!username.isNullOrEmpty()) return "@$username"
    val safe = name.replace("[", "").replace("]", "").ifEmpty { "user" }
    return "[$safe](tg://user?id=$userId)"
}

private val USER_LINK = Regex("^tg://user\\?id=(\\d+)$")

/** After parseMarkdown: [Name](tg://user?id=N) links become real mentions of the user. */
fun linksToMentions(f: TdApi.FormattedText): TdApi.FormattedText = TdApi.FormattedText(
    f.text,
    (f.entities ?: emptyArray()).map { e ->
        val id = (e.type as? TdApi.TextEntityTypeTextUrl)?.url?.let { USER_LINK.find(it)?.groupValues?.get(1)?.toLongOrNull() }
        if (id != null) TdApi.TextEntity(e.offset, e.length, TdApi.TextEntityTypeMentionName(id)) else e
    }.toTypedArray(),
)

/** Before getMarkdownText (which can't express them): mentions of people without username become user links. */
fun mentionsToLinks(f: TdApi.FormattedText): TdApi.FormattedText = TdApi.FormattedText(
    f.text,
    (f.entities ?: emptyArray()).map { e ->
        val t = e.type
        if (t is TdApi.TextEntityTypeMentionName && t.userId != 0L)
            TdApi.TextEntity(e.offset, e.length, TdApi.TextEntityTypeTextUrl("tg://user?id=${t.userId}"))
        else e
    }.toTypedArray(),
)

// --- Typing (td/typing.ts) ---

data class ChatActionEntry(val name: String, val action: TdApi.ChatAction)

private fun verb(action: TdApi.ChatAction): Pair<String, String>? = when (action) {
    is TdApi.ChatActionRecordingVoiceNote -> "записывает голосовое" to "записывают голосовые"
    is TdApi.ChatActionRecordingVideoNote -> "записывает видеосообщение" to "записывают видеосообщения"
    is TdApi.ChatActionUploadingPhoto -> "отправляет фото" to "отправляют фото"
    is TdApi.ChatActionUploadingVideo -> "отправляет видео" to "отправляют видео"
    is TdApi.ChatActionUploadingDocument -> "отправляет файл" to "отправляют файлы"
    is TdApi.ChatActionChoosingSticker -> "выбирает стикер" to "выбирают стикеры"
    else -> null
}

/**
 * The words next to the animated dots: typing is shown by the dots alone, so it has no verb — "" in a private
 * chat, "Аня" / "Аня и Борис" / "Аня и ещё 2" in groups. Other actions keep theirs. null when nobody does anything.
 */
fun typingText(entries: List<ChatActionEntry>, isPrivate: Boolean): String? {
    if (entries.isEmpty()) return null
    val first = entries[0].action
    val allSame = entries.all { it.action.constructor == first.constructor }
    val (one, many) = when {
        allSame && first is TdApi.ChatActionTyping -> "" to ""
        allSame -> verb(first) ?: ("что-то отправляет" to "что-то отправляют")
        else -> "что-то отправляет" to "что-то отправляют"
    }
    fun join(who: String, v: String) = listOf(who, v).filter { it.isNotEmpty() }.joinToString(" ")
    if (isPrivate) return one
    return when (entries.size) {
        1 -> join(entries[0].name, one)
        2 -> join("${entries[0].name} и ${entries[1].name}", many)
        else -> join("${entries[0].name} и ещё ${entries.size - 1}", many)
    }
}

/** Russian plural: plural(5, "участник", "участника", "участников") → "участников". */
fun plural(n: Long, one: String, few: String, many: String): String {
    val d = n % 10
    val dd = n % 100
    if (d == 1L && dd != 11L) return one
    if (d in 2..4 && (dd < 12 || dd > 14)) return few
    return many
}

// --- User status (td/userStatus.ts) ---

private val RU = Locale.forLanguageTag("ru")

/** Online right now: TDLib's "online" status is valid until `expires`. */
fun isOnline(status: TdApi.UserStatus?, nowSec: Long = System.currentTimeMillis() / 1000): Boolean =
    status is TdApi.UserStatusOnline && status.expires > nowSec

private fun sameDay(a: Date, b: Date): Boolean {
    val x = Calendar.getInstance().apply { time = a }
    val y = Calendar.getInstance().apply { time = b }
    return x.get(Calendar.YEAR) == y.get(Calendar.YEAR) && x.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR)
}

private fun clock(d: Date) = SimpleDateFormat("HH:mm", RU).format(d)

/** Telegram-style header line: "в сети", "был(а) 5 минут назад", "был(а) вчера в 14:32", "был(а) недавно"… */
fun statusText(status: TdApi.UserStatus?, now: Date = Date()): String = when (status) {
    is TdApi.UserStatusOnline -> if (isOnline(status, now.time / 1000)) "в сети" else lastSeen(status.expires.toLong(), now)
    is TdApi.UserStatusOffline -> lastSeen(status.wasOnline.toLong(), now)
    is TdApi.UserStatusRecently -> "был(а) недавно"
    is TdApi.UserStatusLastWeek -> "был(а) на этой неделе"
    is TdApi.UserStatusLastMonth -> "был(а) в этом месяце"
    else -> ""
}

private fun lastSeen(unix: Long, now: Date): String {
    if (unix == 0L) return "был(а) давно"
    val ago = maxOf(0L, now.time / 1000 - unix)
    if (ago < 60) return "был(а) только что"
    if (ago < 3600) {
        val n = ago / 60
        return "был(а) $n ${plural(n, "минуту", "минуты", "минут")} назад"
    }
    val d = Date(unix * 1000)
    if (sameDay(d, now)) return "был(а) в ${clock(d)}"
    val yesterday = Calendar.getInstance().apply { time = now; add(Calendar.DAY_OF_YEAR, -1) }.time
    if (sameDay(d, yesterday)) return "был(а) вчера в ${clock(d)}"
    return "был(а) ${SimpleDateFormat("dd.MM.yy", RU).format(d)}"
}

// --- Read status (td/readStatus.ts) ---

enum class ReadStatus { Pending, Failed, Sent, Read }

/**
 * Telegram-style ticks for my messages: 🕓 sending, ⚠ failed, ✓ delivered to Telegram, ✓✓ read by the other side.
 */
fun readStatus(m: TdApi.Message, lastReadOutboxId: Long): ReadStatus? {
    if (!m.isOutgoing) return null
    return when (m.sendingState) {
        is TdApi.MessageSendingStatePending -> ReadStatus.Pending
        is TdApi.MessageSendingStateFailed -> ReadStatus.Failed
        else -> if (m.id <= lastReadOutboxId) ReadStatus.Read else ReadStatus.Sent
    }
}

// --- Time (zen/time.ts) ---

/** "14:05" for today, "3 дек., 14:05" otherwise. */
fun messageTime(unix: Int, now: Date = Date()): String {
    val d = Date(unix * 1000L)
    return if (sameDay(d, now)) clock(d) else dateTime(unix)
}

/** "3 дек., 14:05". */
fun dateTime(unix: Int): String = SimpleDateFormat("d MMM, HH:mm", RU).format(Date(unix * 1000L))

/** "среда, 3 декабря" for day headers. */
fun dayTitle(unix: Int): String = SimpleDateFormat("EEEE, d MMMM", RU).format(Date(unix * 1000L))

fun sameDay(a: Int, b: Int) = sameDay(Date(a * 1000L), Date(b * 1000L))

// --- Reactions (zen/reactions.ts) ---

/** Text for a reaction chip. Custom emoji need sticker rendering, so they show as a neutral mark. */
fun reactionLabel(type: TdApi.ReactionType): String = when (type) {
    is TdApi.ReactionTypeEmoji -> type.emoji
    is TdApi.ReactionTypeCustomEmoji -> "✦"
    else -> "⭐"
}

fun sameReaction(a: TdApi.ReactionType, b: TdApi.ReactionType): Boolean = when {
    a is TdApi.ReactionTypeEmoji && b is TdApi.ReactionTypeEmoji -> a.emoji == b.emoji
    a is TdApi.ReactionTypeCustomEmoji && b is TdApi.ReactionTypeCustomEmoji -> a.customEmojiId == b.customEmojiId
    else -> a.constructor == b.constructor && a !is TdApi.ReactionTypeEmoji && a !is TdApi.ReactionTypeCustomEmoji
}

fun reactionKey(type: TdApi.ReactionType): String = when (type) {
    is TdApi.ReactionTypeEmoji -> "e:${type.emoji}"
    is TdApi.ReactionTypeCustomEmoji -> "c:${type.customEmojiId}"
    else -> "p"
}

// --- Digest (zen/digest.ts) ---

/** What the "media for a period" screen collects. */
enum class DigestKind { Photo, Video, Gif, Link, Forward }

/** The kinds a message counts as (empty: not shown there). A forward with a photo is both. */
fun digestKinds(m: TdApi.Message): List<DigestKind> {
    val kinds = mutableListOf<DigestKind>()
    if (m.forwardInfo != null) kinds += DigestKind.Forward
    when (m.content) {
        is TdApi.MessagePhoto -> kinds += DigestKind.Photo
        is TdApi.MessageVideo, is TdApi.MessageVideoNote -> kinds += DigestKind.Video
        is TdApi.MessageAnimation -> kinds += DigestKind.Gif
    }
    val c = m.content
    val text: TdApi.FormattedText? = when (c) {
        is TdApi.MessageText -> c.text
        is TdApi.MessagePhoto -> c.caption
        is TdApi.MessageVideo -> c.caption
        is TdApi.MessageAnimation -> c.caption
        is TdApi.MessageDocument -> c.caption
        else -> null
    }
    val hasPreview = c is TdApi.MessageText && c.linkPreview != null
    if (hasPreview || text?.entities?.any { it.type is TdApi.TextEntityTypeUrl || it.type is TdApi.TextEntityTypeTextUrl } == true)
        kinds += DigestKind.Link
    return kinds
}

/** Period length in seconds; amounts are clamped to 1…(a year). */
fun periodSeconds(amount: Int, unit: DigestUnit): Long {
    val n = amount.coerceIn(1, if (unit == DigestUnit.Days) 365 else 24 * 365)
    return n * if (unit == DigestUnit.Days) 86400L else 3600L
}

/** "за 24 часа", "за 3 дня", "за 7 дней". */
fun periodLabel(amount: Int, unit: DigestUnit): String {
    val n = maxOf(1, amount).toLong()
    val word = if (unit == DigestUnit.Days) plural(n, "день", "дня", "дней") else plural(n, "час", "часа", "часов")
    return "за $n $word"
}

// --- Emoji (zen/emoji.ts) ---

/** True for messages made of 1–3 emoji and nothing else: Telegram shows them large. */
fun isJumboEmoji(text: String): Boolean {
    val t = text.trim()
    if (t.isEmpty()) return false
    val stripped = t.filterNot { it.isWhitespace() }
    var count = 0
    var i = 0
    val it = java.text.BreakIterator.getCharacterInstance()
    it.setText(stripped)
    var start = it.first()
    var end = it.next()
    while (end != java.text.BreakIterator.DONE) {
        val g = stripped.substring(start, end)
        if (!isEmojiGrapheme(g)) return false
        count++
        if (count > 3) return false
        start = end
        end = it.next()
        i++
    }
    return count in 1..3
}

private fun isEmojiGrapheme(g: String): Boolean {
    val cps = g.codePoints().toArray()
    if (cps.isEmpty()) return false
    // Digits, # and * alone are "emoji components" too, but not emoji.
    if (cps.all { it in '0'.code..'9'.code || it == '#'.code || it == '*'.code }) return false
    return cps.any { isPictographic(it) } && cps.all {
        isPictographic(it) || it == 0x200D || it == 0xFE0F || it == 0x20E3 || it in 0x1F3FB..0x1F3FF ||
            it in 0x1F1E6..0x1F1FF || it in 0xE0020..0xE007F || it in '0'.code..'9'.code || it == '#'.code || it == '*'.code
    }
}

private fun isPictographic(cp: Int): Boolean =
    cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2300..0x23FF || cp in 0x2B00..0x2BFF ||
        cp in 0x1F1E6..0x1F1FF || cp == 0x00A9 || cp == 0x00AE || cp == 0x203C || cp == 0x2049 || cp == 0x2122 ||
        cp == 0x2139 || cp in 0x2194..0x21AA || cp == 0x24C2 || cp in 0x25AA..0x25FE || cp == 0x3030 || cp == 0x303D ||
        cp == 0x3297 || cp == 0x3299 || cp in 0x2934..0x2935

val EMOJI_GROUPS: List<Pair<String, List<String>>> = listOf(
    "Смайлы" to "😀 😃 😄 😁 😆 😅 😂 🤣 🙂 🙃 😉 😊 😇 🥰 😍 🤩 😘 😗 😚 😋 😛 😜 🤪 😝 🤑 🤗 🤭 🤫 🤔 🤐 🤨 😐 😑 😶 😏 😒 🙄 😬 😌 😔 😪 😴 😷 🤒 🤕 🤢 🤮 🥵 🥶 🥴 😵 🤯 🤠 🥳 😎 🤓 🧐 😕 😟 🙁 😮 😯 😲 😳 🥺 😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 💀 💩 🤡 👻 👽 🤖",
    "Жесты" to "👍 👎 👌 🤌 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ ✋ 🤚 🖐 🖖 👋 🤝 🙏 👏 🙌 👐 🤲 💪 ✍️ 🫶 🤷 🤦 🙋 🙇",
    "Сердца" to "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 💯 💢 💥 💫 💦 💨 🔥 ✨ ⭐ 🌟",
    "Природа" to "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🐔 🐧 🐦 🦆 🦉 🐺 🐴 🦄 🐝 🦋 🐌 🐞 🐢 🐍 🐙 🐬 🐳 🌸 🌹 🌻 🌷 🌱 🌲 🍀 🍁 ☀️ 🌙 ⛅ 🌧 ❄️ 🌈",
    "Еда" to "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍒 🍑 🥭 🍍 🥥 🥑 🍅 🥕 🌽 🥔 🍞 🥐 🧀 🥚 🍳 🥞 🥓 🍔 🍟 🍕 🌭 🥪 🌮 🍝 🍜 🍣 🍰 🎂 🍫 🍬 🍩 🍪 ☕ 🍵 🍺 🍻 🥂 🍷 🥃",
    "Разное" to "🎉 🎊 🎁 🎈 🏆 ⚽ 🏀 🎮 🎲 🎵 🎶 🎤 🎧 📷 📱 💻 ⌚ 💡 📌 📎 ✏️ 📝 📅 📦 💰 💳 🚗 🚕 🚌 ✈️ 🚀 🏠 🏖 ⏰ ⌛ ✅ ❌ ❓ ❗ ⚠️ 🆗 🆒 🆕",
).map { (name, list) -> name to list.split(" ") }

// --- Seen marks of the media screen (digestSeen.ts) ---

/** The oldest marks are dropped past this many. */
const val MAX_SEEN = 50000

/** Insertion order is kept, so trimming drops the oldest marks. */
fun <T> trimmed(list: List<T>, max: Int = MAX_SEEN): List<T> = if (list.size > max) list.subList(list.size - max, list.size) else list

// --- Sending pictures (td/sendMedia.ts) ---

/** Telegram keeps photos at most 2560 px on a side; bigger ones are only slower to upload. */
const val MAX_PHOTO_SIDE = 2560

/** PNGs up to this size go as they are (screenshots stay sharp); bigger ones become JPEG. */
const val PNG_AS_IS = 1_000_000L

/** JPEGs above this are saved at an unusually high quality: re-encoding makes them several times smaller. */
const val JPEG_AS_IS = 4_000_000L

/**
 * Whether an image of this type, size and dimensions is sent unchanged, or re-encoded as JPEG first. [rotated]: the
 * camera only noted how the phone was held (EXIF) — the pixels themselves have to be turned.
 */
fun needsReencode(type: String, bytes: Long, width: Int, height: Int, rotated: Boolean = false): Boolean {
    if (type == "image/gif") return false // animations go as they are
    if (rotated || maxOf(width, height) > MAX_PHOTO_SIDE) return true
    if (type == "image/jpeg") return bytes > JPEG_AS_IS
    if (type == "image/png") return bytes > PNG_AS_IS
    return true // HEIC, WebP, BMP…: Telegram may refuse them as photos
}

/** Case- and ё-insensitive matching for searches. */
fun normalize(s: String) = s.lowercase(RU).replace('ё', 'е')

// --- YouTube link previews ---

private val YOUTUBE_HOST = Regex("^(?:https?://)?(?:[a-z0-9-]+\\.)*(?:youtube\\.com|youtu\\.be|youtube-nocookie\\.com)(?:[/?#:]|$)", RegexOption.IGNORE_CASE)

/** A YouTube link (video, short, live, channel): its preview is shown as a video card. */
fun isYouTubeUrl(url: String?): Boolean = url != null && YOUTUBE_HOST.containsMatchIn(url.trim())

private val YOUTUBE_ID = Regex(
    "^(?:https?://)?(?:[a-z0-9-]+\\.)*(?:youtu\\.be/|youtube(?:-nocookie)?\\.com/(?:(?:shorts|live|embed|v)/|watch/?\\?(?:[^#]*&)?v=))" +
        "([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])",
    RegexOption.IGNORE_CASE,
)

/** The video's id in a YouTube link (watch, youtu.be, shorts, live, embed); null for channels, playlists, other sites. */
fun youTubeId(url: String?): String? = url?.let { YOUTUBE_ID.find(it.trim())?.groupValues?.get(1) }

/** A YouTube video linked in a message: what its preview card shows. */
class YouTubeVideo(
    /** null for a channel or a playlist: there is only what Telegram gave. */
    val id: String?,
    /** The link as it was sent (keeps the start time and so on). */
    val url: String,
    /** From Telegram's link preview; empty when it gave none, then YouTube is asked. */
    val title: String,
    val author: String,
    val duration: Int,
    val sizes: List<TdApi.PhotoSize>,
)

/**
 * The YouTube video to preview under a text message: the one Telegram made a link preview for, otherwise the first
 * one linked. Links under a spoiler don't count: the picture would give them away.
 */
fun youTubeVideo(content: TdApi.MessageText): YouTubeVideo? {
    val text = content.text?.text.orEmpty()
    val entities = content.text?.entities.orEmpty()
    val spoilers = entities.filter { it.type is TdApi.TextEntityTypeSpoiler }
    val links = entities.filter { e -> spoilers.none { it.offset < e.offset + e.length && e.offset < it.offset + it.length } }.mapNotNull { e ->
        val url = when (val t = e.type) {
            is TdApi.TextEntityTypeTextUrl -> t.url
            is TdApi.TextEntityTypeUrl -> text.substring(e.offset.coerceIn(0, text.length), (e.offset + e.length).coerceIn(0, text.length))
            else -> null
        }
        youTubeId(url)?.let { it to if ("://" in url!!) url else "https://$url" }
    }
    val preview = content.linkPreview
    val previewId = youTubeId(preview?.url)
    val (id, url) = links.firstOrNull { it.first == previewId } ?: links.firstOrNull()
        // A channel, or a video behind some short link: Telegram knows better than the text.
        ?: if (preview != null && spoilers.isEmpty() && isYouTubeUrl(preview.url)) previewId to preview.url else return null
    if (preview == null || id != previewId) return YouTubeVideo(id, url, "", "", 0, emptyList())
    val (photo, duration) = when (val t = preview.type) {
        is TdApi.LinkPreviewTypeEmbeddedVideoPlayer -> t.thumbnail to t.duration
        is TdApi.LinkPreviewTypeVideo -> t.cover to (t.video?.duration ?: 0)
        is TdApi.LinkPreviewTypePhoto -> t.photo to 0
        is TdApi.LinkPreviewTypeArticle -> t.photo to 0
        else -> null to 0
    }
    return YouTubeVideo(id, url, preview.title.orEmpty(), preview.author.orEmpty(), duration, photo?.sizes.orEmpty().toList())
}

/** "4:05", "1:02:03". */
fun durationText(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
