package de.danil.zenchat.core

import org.drinkless.tdlib.TdApi

/** What the UI shows in place of a message's content. */
sealed interface MessageBody {
    data class Text(
        val text: String, val entities: Array<TdApi.TextEntity>? = null,
        /** The YouTube video linked in it, and whether its preview waits behind a button. */
        val youTube: YouTubeVideo? = null, val previewHidden: Boolean = false,
    ) : MessageBody
    data class Photo(val sizes: List<TdApi.PhotoSize>, val caption: String, val captionEntities: Array<TdApi.TextEntity>? = null) : MessageBody
    data class Sticker(val sticker: TdApi.Sticker) : MessageBody
    data class Animation(val animation: TdApi.Animation, val caption: String, val captionEntities: Array<TdApi.TextEntity>? = null) : MessageBody
    data class Video(val video: TdApi.Video, val caption: String, val captionEntities: Array<TdApi.TextEntity>? = null) : MessageBody
    /** Any other file: its name and size, to download and open. */
    data class File(val document: TdApi.Document, val caption: String, val captionEntities: Array<TdApi.TextEntity>? = null) : MessageBody
    data class Placeholder(val label: String, val caption: String = "", val captionEntities: Array<TdApi.TextEntity>? = null) : MessageBody
    data class Forwarded(val source: String) : MessageBody
}

data class RenderOptions(
    /** Zen mode: forwards and media are replaced by labels. */
    val zen: Boolean,
    /** In zen mode, still show stickers and GIFs. */
    val zenShowStickers: Boolean = false,
    /** Zen mode, but media of this message is shown anyway. */
    val showMedia: Boolean = false,
    /** Zen mode, but a forward is shown with its content. */
    val showForwards: Boolean = false,
    /** Name of the chat / person a forward comes from, if known. */
    val forwardSource: String = "",
    /** Per kind, overriding the zen defaults above: photos (and pictures sent as files), videos, stickers with GIFs. */
    val hidePhotos: Boolean? = null,
    val hideVideos: Boolean? = null,
    val hideStickers: Boolean? = null,
    /** YouTube previews wait behind a button. */
    val hidePreviews: Boolean = false,
)

const val FORWARD_NOTICE = "↪ репост"

fun forwardNotice(source: String) = if (source.isNotEmpty()) "$FORWARD_NOTICE ($source)" else FORWARD_NOTICE

/** Entities of a formatted text, or null when there are none. */
private fun ents(f: TdApi.FormattedText?) = f?.entities?.takeIf { it.isNotEmpty() }

fun render(forwardInfo: TdApi.MessageForwardInfo?, content: TdApi.MessageContent?, o: RenderOptions): MessageBody {
    if (o.zen && !o.showForwards && forwardInfo != null) return MessageBody.Forwarded(o.forwardSource)
    return renderContent(content, o)
}

fun render(message: TdApi.Message, zen: Boolean) = render(message.forwardInfo, message.content, RenderOptions(zen = zen))

fun renderContent(content: TdApi.MessageContent?, o: RenderOptions): MessageBody {
    val zen = o.zen && !o.showMedia
    val hidePhotos = o.hidePhotos ?: zen
    val hideVideos = o.hideVideos ?: zen
    val hideStickers = o.hideStickers ?: (zen && !o.zenShowStickers)
    val captionF: TdApi.FormattedText? = when (content) {
        is TdApi.MessagePhoto -> content.caption
        is TdApi.MessageVideo -> content.caption
        is TdApi.MessageAnimation -> content.caption
        is TdApi.MessageDocument -> content.caption
        is TdApi.MessageVoiceNote -> content.caption
        is TdApi.MessageAudio -> content.caption
        is TdApi.MessagePaidMedia -> content.caption
        else -> null
    }
    val caption = captionF?.text.orEmpty()
    val captionEntities = ents(captionF)
    fun ph(label: String, c: String = "") =
        MessageBody.Placeholder(label, c, if (c.isNotEmpty()) captionEntities else null)
    return when (content) {
        null -> ph("[сообщение]")
        // Where videos are hidden, a YouTube link stays just a link; where previews are, there is a button to show it.
        is TdApi.MessageText -> MessageBody.Text(
            content.text?.text.orEmpty(), ents(content.text),
            if (hideVideos && !o.hidePreviews) null else youTubeVideo(content), o.hidePreviews,
        )
        // A message of a single emoji arrives as its own type (Telegram animates it); show the emoji itself.
        is TdApi.MessageAnimatedEmoji -> MessageBody.Text(content.emoji.orEmpty())
        is TdApi.MessagePhoto ->
            if (hidePhotos || content.photo == null) ph("[фото]", caption)
            else MessageBody.Photo(content.photo.sizes.toList(), caption, captionEntities)
        is TdApi.MessageVideo ->
            if (hideVideos || content.video?.video == null) ph("[видео]", caption)
            else MessageBody.Video(content.video, caption, captionEntities)
        is TdApi.MessageAnimation ->
            if (hideStickers || content.animation == null) ph("[GIF]", caption)
            else MessageBody.Animation(content.animation, caption, captionEntities)
        is TdApi.MessageSticker ->
            if (hideStickers || content.sticker == null) ph("[стикер]") else MessageBody.Sticker(content.sticker)
        is TdApi.MessageVideoNote -> ph("[видеосообщение]")
        is TdApi.MessageVoiceNote -> ph("[голосовое]", caption)
        is TdApi.MessageAudio -> ph("[аудио]", caption)
        is TdApi.MessageDocument -> {
            // A picture sent "as a file" (without compression) is shown like a photo.
            val doc = content.document
            when {
                doc?.document == null -> ph(fileLabel(doc), caption)
                !isImageMime(doc.mimeType) -> MessageBody.File(doc, caption, captionEntities)
                hidePhotos -> ph(fileLabel(doc), caption)
                else -> MessageBody.Photo(listOf(imageDocumentSize(doc.document, doc.thumbnail)), caption, captionEntities)
            }
        }
        is TdApi.MessagePaidMedia -> ph("[платное медиа]", caption)
        is TdApi.MessagePoll -> ph("[опрос: ${content.poll?.question?.text.orEmpty()}]")
        is TdApi.MessageLocation, is TdApi.MessageVenue -> ph("[место на карте]")
        is TdApi.MessageContact -> ph("[контакт]")
        is TdApi.MessageStory -> ph("[история]")
        is TdApi.MessageDice -> ph("[${content.emoji.orEmpty()}]")
        is TdApi.MessageCall -> ph("[звонок]")
        is TdApi.MessageChatChangeTitle -> ph("сменили название: ${content.title.orEmpty()}")
        is TdApi.MessageChatAddMembers -> ph("добавили участников")
        is TdApi.MessageChatJoinByLink -> ph("вступил(а) по ссылке")
        is TdApi.MessageChatDeleteMember -> ph("участник вышел")
        is TdApi.MessagePinMessage -> ph("закрепили сообщение")
        else -> ph("[неподдерживаемое сообщение]")
    }
}

/** One-line text for the chat list, reply quotes and notifications. */
fun previewBody(body: MessageBody): String {
    fun join(vararg parts: String?) = parts.filter { !it.isNullOrEmpty() }.joinToString(" ")
    val s = when (body) {
        is MessageBody.Text -> maskSpoilers(body.text, body.entities)
        is MessageBody.Photo -> join("[фото]", maskSpoilers(body.caption, body.captionEntities))
        is MessageBody.Sticker -> join(body.sticker.emoji, "стикер")
        is MessageBody.Animation -> join("[GIF]", maskSpoilers(body.caption, body.captionEntities))
        is MessageBody.Video -> join("[видео]", maskSpoilers(body.caption, body.captionEntities))
        is MessageBody.File -> join(fileLabel(body.document), maskSpoilers(body.caption, body.captionEntities))
        is MessageBody.Placeholder -> join(body.label, maskSpoilers(body.caption, body.captionEntities))
        is MessageBody.Forwarded -> forwardNotice(body.source)
    }
    return s.replace('\n', ' ')
}

private fun fileLabel(doc: TdApi.Document?) = "[файл: ${doc?.fileName.orEmpty()}]"

/**
 * The file of an image document as a photo size. Its real size isn't known before download, so the thumbnail
 * gives the proportions (the box only needs those).
 */
private fun imageDocumentSize(file: TdApi.File, thumbnail: TdApi.Thumbnail?): TdApi.PhotoSize {
    val w = thumbnail?.width ?: 0
    val h = thumbnail?.height ?: 0
    val k = if (w > 0 && h > 0) 1280.0 / maxOf(w, h) else 0.0
    return TdApi.PhotoSize("document", file, Math.round(w * k).toInt(), Math.round(h * k).toInt(), IntArray(0))
}
