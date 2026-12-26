package de.danil.zenchat.core

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Date

// Ported from ZenChat Desktop's vitest suites: the same rules must give the same answers on both platforms.

private fun ft(s: String, vararg e: TdApi.TextEntity) = TdApi.FormattedText(s, arrayOf(*e))
private fun ent(offset: Int, length: Int, type: TdApi.TextEntityType) = TdApi.TextEntity(offset, length, type)
private fun text(s: String, vararg e: TdApi.TextEntity) = TdApi.MessageText().apply { text = ft(s, *e) }
private fun photo(caption: String = "") = TdApi.MessagePhoto().apply {
    this.photo = TdApi.Photo().apply { sizes = emptyArray() }
    this.caption = ft(caption)
}
private fun file(id: Int) = TdApi.File().apply { this.id = id; local = TdApi.LocalFile(); remote = TdApi.RemoteFile() }
private fun stickerContent() = TdApi.MessageSticker().apply {
    sticker = TdApi.Sticker().apply { width = 512; height = 512; emoji = "😀"; format = TdApi.StickerFormatWebp(); sticker = file(1) }
}
private fun gif() = TdApi.MessageAnimation().apply {
    animation = TdApi.Animation().apply { width = 320; height = 240; mimeType = "video/mp4"; animation = file(2) }
    caption = ft("")
}
private fun video() = TdApi.MessageVideo().apply {
    video = TdApi.Video().apply { width = 640; height = 360; duration = 12; video = file(9) }
    caption = ft("")
}
private val FWD = TdApi.MessageForwardInfo()
private fun fwd(origin: TdApi.MessageOrigin?) = origin?.let { TdApi.MessageForwardInfo().apply { this.origin = it } }
private fun msg(content: TdApi.MessageContent, forwarded: Boolean = false) =
    TdApi.Message().apply { this.content = content; forwardInfo = if (forwarded) TdApi.MessageForwardInfo() else null }

class RendererTest {
    private fun r(c: TdApi.MessageContent, forwarded: Boolean, o: RenderOptions) = render(if (forwarded) FWD else null, c, o)

    @Test fun hidesForwardsInZen() {
        assertEquals(MessageBody.Forwarded(""), r(text("секрет"), true, RenderOptions(zen = true)))
        assertEquals(MessageBody.Forwarded(""), r(photo(), true, RenderOptions(zen = true)))
    }

    @Test fun showsForwardsWithoutZen() {
        assertEquals("привет", (r(text("привет"), true, RenderOptions(zen = false)) as MessageBody.Text).text)
    }

    @Test fun photoLabelKeepsCaption() {
        val body = r(photo("подпись"), false, RenderOptions(zen = true)) as MessageBody.Placeholder
        assertEquals("[фото]", body.label)
        assertEquals("подпись", body.caption)
        assertEquals("[фото] подпись", previewBody(body))
        assertTrue(r(photo(), false, RenderOptions(zen = false)) is MessageBody.Photo)
    }

    @Test fun stickersAndGifs() {
        assertEquals("[стикер]", (r(stickerContent(), false, RenderOptions(zen = true)) as MessageBody.Placeholder).label)
        assertEquals("[GIF]", (r(gif(), false, RenderOptions(zen = true)) as MessageBody.Placeholder).label)
        assertTrue(r(stickerContent(), false, RenderOptions(zen = false)) is MessageBody.Sticker)
        assertTrue(r(gif(), false, RenderOptions(zen = false)) is MessageBody.Animation)
        assertTrue(r(stickerContent(), false, RenderOptions(zen = true, zenShowStickers = true)) is MessageBody.Sticker)
        assertTrue(r(gif(), false, RenderOptions(zen = true, zenShowStickers = true)) is MessageBody.Animation)
        assertTrue(r(photo(), false, RenderOptions(zen = true, zenShowStickers = true)) is MessageBody.Placeholder)
    }

    @Test fun namesForwardSource() {
        assertEquals(MessageBody.Forwarded("Новости"), r(text("x"), true, RenderOptions(zen = true, forwardSource = "Новости")))
        assertEquals("$FORWARD_NOTICE (Новости)", forwardNotice("Новости"))
    }

    @Test fun animatedEmojiIsText() {
        val c = TdApi.MessageAnimatedEmoji().apply { emoji = "🔥" }
        assertEquals("🔥", (r(c, false, RenderOptions(zen = true)) as MessageBody.Text).text)
    }

    @Test fun chosenSendersAndForwards() {
        assertTrue(r(photo(), false, RenderOptions(zen = true, showMedia = true)) is MessageBody.Photo)
        assertTrue(r(photo(), true, RenderOptions(zen = true, showMedia = true)) is MessageBody.Forwarded)
        assertTrue(r(photo(), true, RenderOptions(zen = true, showMedia = true, showForwards = true)) is MessageBody.Photo)
        assertEquals("новость", (r(text("новость"), true, RenderOptions(zen = true, showForwards = true)) as MessageBody.Text).text)
    }

    @Test fun eachKindOnItsOwn() {
        assertTrue(r(video(), false, RenderOptions(zen = false)) is MessageBody.Video)
        assertEquals("[видео]", (r(video(), false, RenderOptions(zen = false, hideVideos = true)) as MessageBody.Placeholder).label)
        assertTrue(r(photo(), false, RenderOptions(zen = false, hideVideos = true)) is MessageBody.Photo)
        assertTrue(r(photo(), false, RenderOptions(zen = false, hidePhotos = true)) is MessageBody.Placeholder)
        assertTrue(r(stickerContent(), false, RenderOptions(zen = false, hidePhotos = true, hideVideos = true)) is MessageBody.Sticker)
        assertTrue(r(stickerContent(), false, RenderOptions(zen = false, hideStickers = true)) is MessageBody.Placeholder)
    }

    @Test fun plainTextStays() {
        assertEquals("как дела?", (r(text("как дела?"), false, RenderOptions(zen = true)) as MessageBody.Text).text)
    }

    private fun doc(mime: String) = TdApi.MessageDocument().apply {
        caption = ft("")
        document = TdApi.Document().apply {
            fileName = "a.png"
            mimeType = mime
            thumbnail = TdApi.Thumbnail(TdApi.ThumbnailFormatJpeg(), 320, 160, file(7))
            document = file(7)
        }
    }

    @Test fun imageDocumentsAsPhotos() {
        val body = renderContent(doc("image/png"), RenderOptions(zen = false))
        assertTrue(body is MessageBody.Photo)
        val size = (body as MessageBody.Photo).sizes[0]
        assertEquals(1280, size.width)
        assertEquals(640, size.height)
        // Other files are cards with a name, never hidden: there is no picture in them.
        assertTrue(renderContent(doc("application/pdf"), RenderOptions(zen = false)) is MessageBody.File)
        assertTrue(renderContent(doc("application/pdf"), RenderOptions(zen = true)) is MessageBody.File)
        assertTrue(renderContent(doc("image/png"), RenderOptions(zen = true)) is MessageBody.Placeholder)
        assertTrue(renderContent(doc("image/png"), RenderOptions(zen = true, showMedia = true)) is MessageBody.Photo)
    }
}

class PolicyTest {
    private fun run(
        kind: ChatKind, s: Settings = Settings(), mentionsMe: Boolean = false, muted: Boolean = false, open: Boolean = false,
        outgoing: Boolean = false, age: Long = 5, channelNotify: Boolean = false,
    ) = NotificationPolicy.decide(kind, outgoing, mentionsMe, muted, open, age, s, channelNotify)

    @Test fun privateChats() {
        assertEquals(NotifyChannel.Private, run(ChatKind.Private))
        assertNull(run(ChatKind.Private, muted = true))
        assertNull(run(ChatKind.Private, Settings(notifyPrivate = false)))
    }

    @Test fun groups() {
        assertNull(run(ChatKind.Group))
        assertEquals(NotifyChannel.Group, run(ChatKind.Group, mentionsMe = true))
        assertEquals(NotifyChannel.Group, run(ChatKind.Group, mentionsMe = true, muted = true))
        val all = Settings(groupNotifyMode = GroupNotifyMode.All)
        assertEquals(NotifyChannel.Group, run(ChatKind.Group, all))
        assertNull(run(ChatKind.Group, all, muted = true))
        assertNull(run(ChatKind.Group, Settings(groupNotifyMode = GroupNotifyMode.Off), mentionsMe = true))
    }

    @Test fun channels() {
        assertNull(run(ChatKind.Channel))
        assertEquals(NotifyChannel.Group, run(ChatKind.Channel, channelNotify = true))
        assertNull(run(ChatKind.Channel, channelNotify = true, open = true))
        assertNull(run(ChatKind.Channel, mentionsMe = true))
    }

    @Test fun silences() {
        assertNull(run(ChatKind.Private, open = true))
        assertNull(run(ChatKind.Private, outgoing = true))
        assertNull(run(ChatKind.Private, age = NotificationPolicy.MAX_AGE_SECONDS + 1))
    }

    @Test fun chatFilter() {
        val contacts = setOf(1L, 2L)
        val on = Settings(filterChats = true, visibleGroupIds = listOf(100))
        assertTrue(isChatVisible(ChatKind.Private, 10, 1, on) { it in contacts })
        assertFalse(isChatVisible(ChatKind.Private, 11, 3, on) { it in contacts })
        assertTrue(isChatVisible(ChatKind.Group, 100, 0, on) { it in contacts })
        assertFalse(isChatVisible(ChatKind.Group, 101, 0, on) { it in contacts })
        assertFalse(isChatVisible(ChatKind.Channel, 102, 0, on) { it in contacts })
        val off = Settings(filterChats = false)
        assertTrue(isChatVisible(ChatKind.Private, 11, 3, off) { it in contacts })
        assertTrue(isChatVisible(ChatKind.Group, 101, 0, off) { it in contacts })
    }
}

class FormatTest {
    @Test fun nestedStyles() {
        val s = segments("bold italic plain", arrayOf(ent(0, 11, TdApi.TextEntityTypeBold()), ent(5, 6, TdApi.TextEntityTypeItalic())))
        assertEquals(
            listOf(Segment("bold ", listOf(Style.Bold)), Segment("italic", listOf(Style.Bold, Style.Italic)), Segment(" plain", emptyList())),
            s,
        )
    }

    @Test fun links() {
        val s = segments("see example.com #tag", arrayOf(ent(4, 11, TdApi.TextEntityTypeUrl()), ent(16, 4, TdApi.TextEntityTypeHashtag())))
        assertEquals(Segment("example.com", listOf(Style.Link("https://example.com"))), s[1])
        assertEquals(listOf(Style.Link("https://t.me")), segments("x", arrayOf(ent(0, 1, TdApi.TextEntityTypeTextUrl("https://t.me"))))[0].styles)
    }

    @Test fun utf16Offsets() {
        assertEquals(Segment("hi", listOf(Style.Bold)), segments("😀 hi", arrayOf(ent(3, 2, TdApi.TextEntityTypeBold()))).last())
    }

    @Test fun spoilers() {
        assertEquals("the end: ▒▒ ▒▒▒▒", maskSpoilers("the end: he dies", arrayOf(ent(9, 7, TdApi.TextEntityTypeSpoiler()))))
        assertEquals("plain", maskSpoilers("plain", null))
    }

    @Test fun wrap() = assertEquals(Wrapped("say **hi** now", 6, 8), wrapSelection("say hi now", 4, 6, "**"))
}

class MentionsTest {
    @Test fun query() {
        assertEquals(MentionQuery(7, "ан"), mentionQuery("привет @ан", 10))
        assertEquals(MentionQuery(0, ""), mentionQuery("@", 1))
        assertNull(mentionQuery("mail@host", 9))
        assertNull(mentionQuery("@anna done", 10))
    }

    @Test fun insert() = assertEquals(Inserted("hi @anna !", 9), insertMention("hi @an!", 3, 6, "@anna"))

    @Test fun markup() {
        assertEquals("@anya", mentionMarkup(5, "Аня", "anya"))
        assertEquals("[Аня x](tg://user?id=5)", mentionMarkup(5, "Аня [x]", null))
    }

    @Test fun linksAndBack() {
        val link = ft("Аня", ent(0, 3, TdApi.TextEntityTypeTextUrl("tg://user?id=7")))
        val mention = linksToMentions(link)
        assertEquals(7L, (mention.entities[0].type as TdApi.TextEntityTypeMentionName).userId)
        assertEquals("tg://user?id=7", (mentionsToLinks(mention).entities[0].type as TdApi.TextEntityTypeTextUrl).url)
    }
}

class TypingTest {
    private val anna = ChatActionEntry("Аня", TdApi.ChatActionTyping())
    private val boris = ChatActionEntry("Борис", TdApi.ChatActionTyping())
    private val vera = ChatActionEntry("Вера", TdApi.ChatActionTyping())

    @Test fun typing() {
        assertNull(typingText(emptyList(), false))
        assertEquals("", typingText(listOf(anna), true))
        assertEquals("Аня", typingText(listOf(anna), false))
        assertEquals("Аня и Борис", typingText(listOf(anna, boris), false))
        assertEquals("Аня и ещё 2", typingText(listOf(anna, boris, vera), false))
        assertEquals("Аня записывает голосовое", typingText(listOf(ChatActionEntry("Аня", TdApi.ChatActionRecordingVoiceNote())), false))
        assertEquals("отправляет фото", typingText(listOf(ChatActionEntry("Аня", TdApi.ChatActionUploadingPhoto())), true))
        assertEquals(
            "Аня и Борис что-то отправляют",
            typingText(listOf(anna, ChatActionEntry("Борис", TdApi.ChatActionUploadingPhoto())), false),
        )
    }

    @Test fun plurals() {
        assertEquals(
            listOf("участник", "участника", "участников", "участников", "участников", "участник", "участника", "участников", "участников", "участника"),
            listOf(1L, 2, 5, 11, 12, 21, 22, 25, 111, 104).map { plural(it, "участник", "участника", "участников") },
        )
    }
}

class UserStatusTest {
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = Calendar.getInstance().apply { clear(); set(y, mo, d, h, mi, 0) }.time
    private val now = at(2026, 11, 15, 15, 0)
    private val nowSec = now.time / 1000
    private fun sec(d: Date) = (d.time / 1000).toInt()
    private fun off(was: Int) = statusText(TdApi.UserStatusOffline(was), now)

    @Test fun online() {
        assertTrue(isOnline(TdApi.UserStatusOnline((nowSec + 30).toInt()), nowSec))
        assertFalse(isOnline(TdApi.UserStatusOnline((nowSec - 1).toInt()), nowSec))
        assertFalse(isOnline(TdApi.UserStatusOffline(nowSec.toInt()), nowSec))
        assertFalse(isOnline(null, nowSec))
        assertEquals("в сети", statusText(TdApi.UserStatusOnline((nowSec + 30).toInt()), now))
    }

    @Test fun lastSeen() {
        val n = nowSec.toInt()
        assertEquals("был(а) только что", off(n - 20))
        assertEquals("был(а) 1 минуту назад", off(n - 60))
        assertEquals("был(а) 3 минуты назад", off(n - 3 * 60))
        assertEquals("был(а) 11 минут назад", off(n - 11 * 60))
        assertEquals("был(а) 21 минуту назад", off(n - 21 * 60))
        assertEquals("был(а) в 09:05", off(sec(at(2026, 11, 15, 9, 5))))
        assertEquals("был(а) вчера в 22:30", off(sec(at(2026, 11, 14, 22, 30))))
        assertEquals("был(а) 01.12.26", off(sec(at(2026, 11, 1, 10, 0))))
        assertEquals("был(а) 2 минуты назад", statusText(TdApi.UserStatusOnline(n - 120), now))
    }

    @Test fun hidden() {
        assertEquals("был(а) недавно", statusText(TdApi.UserStatusRecently(), now))
        assertEquals("был(а) на этой неделе", statusText(TdApi.UserStatusLastWeek(), now))
        assertEquals("был(а) в этом месяце", statusText(TdApi.UserStatusLastMonth(), now))
        assertEquals("", statusText(TdApi.UserStatusEmpty(), now))
    }
}

class ReadStatusTest {
    private fun out(id: Long, state: TdApi.MessageSendingState? = null, outgoing: Boolean = true) =
        TdApi.Message().apply { this.id = id; isOutgoing = outgoing; sendingState = state }

    @Test fun states() {
        assertNull(readStatus(out(5, outgoing = false), 10))
        assertEquals(ReadStatus.Pending, readStatus(out(5, TdApi.MessageSendingStatePending()), 0))
        assertEquals(ReadStatus.Failed, readStatus(out(5, TdApi.MessageSendingStateFailed()), 0))
        assertEquals(ReadStatus.Sent, readStatus(out(5), 4))
        assertEquals(ReadStatus.Read, readStatus(out(5), 5))
    }
}

class SendMediaTest {
    @Test fun reencode() {
        assertFalse(needsReencode("image/gif", 50_000_000, 4000, 4000))
        assertFalse(needsReencode("image/jpeg", 3_000_000, 2000, 1500))
        assertFalse(needsReencode("image/png", 300_000, 1200, 800))
        assertTrue(needsReencode("image/png", 8_000_000, 2000, 1500))
        assertTrue(needsReencode("image/jpeg", 3_000_000, 4032, 3024))
        assertTrue(needsReencode("image/tiff", 100_000, 800, 600))
        assertTrue(needsReencode("image/heic", 100_000, 800, 600))
        assertTrue(needsReencode("image/jpeg", 300_000, 1200, 800, rotated = true))
        assertTrue(needsReencode("image/jpeg", 6_000_000, 2560, 1920))
    }

    @Test fun photoOrFile() {
        assertEquals(SendAs.Photo, sendAs("image/jpeg", 4032, 3024, asFile = false))
        assertEquals(SendAs.File, sendAs("image/jpeg", 4032, 3024, asFile = true))
        assertEquals(SendAs.Animation, sendAs("image/gif", 300, 200, asFile = false))
        assertEquals(SendAs.File, sendAs("application/pdf", 0, 0, asFile = false))
        assertEquals(SendAs.File, sendAs("image/svg+xml", 100, 100, asFile = false))
        // Unreadable, or too stretched for a photo.
        assertEquals(SendAs.File, sendAs("image/png", 0, 0, asFile = false))
        assertEquals(SendAs.Photo, sendAs("image/png", 100, 2000, asFile = false))
        assertEquals(SendAs.File, sendAs("image/png", 100, 2001, asFile = false))
    }

    @Test fun albumsOfOneKind() {
        fun split(s: String) = albums(s.toList()) {
            when (it) { 'p' -> SendAs.Photo; 'g' -> SendAs.Animation; else -> SendAs.File }
        }.map { it.joinToString("") }
        assertEquals(emptyList<String>(), split(""))
        assertEquals(listOf("ppp"), split("ppp"))
        assertEquals(listOf("pppppppppp", "pp"), split("p".repeat(12)))
        assertEquals(listOf("pp", "g", "g", "p"), split("ppggp"))
        assertEquals(listOf("p", "ff", "p"), split("pffp"))
        assertEquals(0, captionIndex(3, SendAs.Photo))
        assertEquals(2, captionIndex(3, SendAs.File))
    }

    @Test fun scaling() {
        assertEquals(2560 to 1920, fitInside(4032, 3024, 2560))
        assertEquals(1920 to 2560, fitInside(3024, 4032, 2560))
        assertEquals(800 to 600, fitInside(800, 600, 2560))
        assertEquals(320 to 1, fitInside(100_000, 10, 320))
    }

    @Test fun names() {
        assertEquals("Отчёт 1.pdf", uploadName("Отчёт 1.pdf", "file"))
        assertEquals("passwd", uploadName("../../etc/passwd", "file"))
        assertEquals("a.txt", uploadName("C:\\dir\\a.txt", "file"))
        assertEquals("file", uploadName("..", "file"))
        assertEquals("file", uploadName(" \n", "file"))
        assertEquals("file", uploadName(null, "file"))
        val long = uploadName("я".repeat(300) + ".docx", "file")
        assertTrue(long.length <= 101 && long.endsWith(".docx"))
    }

    @Test fun sizes() {
        assertEquals("", fileSizeText(0))
        assertEquals("512 Б", fileSizeText(512))
        assertEquals("340 КБ", fileSizeText(340 * 1024))
        assertEquals("4,2 МБ", fileSizeText(4_400_000))
        assertEquals("2 МБ", fileSizeText(2 * 1024 * 1024))
        assertEquals("1 МБ", fileSizeText(1020 * 1024))
        assertEquals("1,3 ГБ", fileSizeText(1_400_000_000))
    }

    @Test fun shared() {
        assertEquals("", sharedText(null, null))
        assertEquals("Заметка", sharedText(" ", "Заметка"))
        assertEquals("Статья\nhttps://example.com/a", sharedText("https://example.com/a", "Статья"))
        assertEquals("https://example.com/a", sharedText("https://example.com/a", null))
        // The title is there already, or it isn't a link.
        assertEquals("https://example.com Статья", sharedText("https://example.com Статья", "Статья"))
        assertEquals("Привет", sharedText("Привет", "Тема"))
    }

    @Test fun longTexts() {
        assertEquals(emptyList<String>(), splitText("  ", 10))
        assertEquals(listOf("1234567890"), splitText("1234567890", 10))
        assertEquals(listOf("1234567890", "1"), splitText("12345678901", 10))
        assertEquals(listOf("раз два", "три"), splitText("раз два три", 10))
        assertEquals(listOf("раз два", "три четыре"), splitText("раз два\nтри четыре", 10))
        // A break right at the start is no reason for a tiny message, and an emoji is one character, never cut in two.
        assertEquals(listOf("а бвгдежзи", "клм"), splitText("а бвгдежзиклм", 10))
        assertEquals(listOf("😀".repeat(10), "😀"), splitText("😀".repeat(11), 10))
    }

    @Test fun titles() {
        assertEquals("Отправить фото", attachmentsTitle(1, photos = true))
        assertEquals("Отправить 3 фото", attachmentsTitle(3, photos = true))
        assertEquals("Отправить 2 файла", attachmentsTitle(2, photos = false))
        assertEquals("Отправить 5 файлов", attachmentsTitle(5, photos = false))
    }
}

class BlocklistTest {
    @Test fun keys() {
        assertEquals("chat:-100123", forwardKey(fwd(TdApi.MessageOriginChannel().apply { chatId = -100123 })))
        assertEquals("chat:-5", forwardKey(fwd(TdApi.MessageOriginChat().apply { senderChatId = -5 })))
        assertEquals("user:42", forwardKey(fwd(TdApi.MessageOriginUser().apply { senderUserId = 42 })))
        assertEquals("name:Вася", forwardKey(fwd(TdApi.MessageOriginHiddenUser().apply { senderName = "Вася" })))
        assertEquals("", forwardKey(null))
    }

    @Test fun blocked() {
        val blocked = listOf(BlockedSource("chat:-100123", "Новости"))
        assertTrue(isBlockedForward(fwd(TdApi.MessageOriginChannel().apply { chatId = -100123 }), blocked))
        assertFalse(isBlockedForward(fwd(TdApi.MessageOriginChannel().apply { chatId = -100999 }), blocked))
        assertFalse(isBlockedForward(null, blocked))
    }

    @Test fun addOnce() {
        val one = withBlocked(emptyList(), BlockedSource("chat:1", "A"))
        assertSame(one, withBlocked(one, BlockedSource("chat:1", "A")))
        assertEquals(2, withBlocked(one, BlockedSource("chat:2", "B")).size)
    }
}

class DigestTest {
    @Test fun kinds() {
        assertEquals(listOf(DigestKind.Photo), digestKinds(msg(photo())))
        assertEquals(listOf(DigestKind.Video), digestKinds(msg(video())))
        assertEquals(listOf(DigestKind.Gif), digestKinds(msg(gif())))
        assertEquals(listOf(DigestKind.Link), digestKinds(msg(text("см. https://x.org", ent(4, 13, TdApi.TextEntityTypeUrl())))))
        assertEquals(listOf(DigestKind.Link), digestKinds(msg(text("тут", ent(0, 3, TdApi.TextEntityTypeTextUrl("https://x.org"))))))
        assertEquals(listOf(DigestKind.Forward, DigestKind.Photo), digestKinds(msg(photo(), forwarded = true)))
        assertEquals(emptyList<DigestKind>(), digestKinds(msg(text("привет", ent(0, 6, TdApi.TextEntityTypeBold())))))
        assertEquals(emptyList<DigestKind>(), digestKinds(msg(stickerContent())))
    }

    @Test fun periods() {
        assertEquals(86400L, periodSeconds(24, DigestUnit.Hours))
        assertEquals(3 * 86400L, periodSeconds(3, DigestUnit.Days))
        assertEquals(86400L, periodSeconds(0, DigestUnit.Days))
        assertEquals("за 1 час", periodLabel(1, DigestUnit.Hours))
        assertEquals("за 24 часа", periodLabel(24, DigestUnit.Hours))
        assertEquals("за 11 дней", periodLabel(11, DigestUnit.Days))
        assertEquals("за 21 день", periodLabel(21, DigestUnit.Days))
    }

    @Test fun seenTrim() {
        assertEquals(listOf("b", "c"), trimmed(listOf("a", "b", "c"), 2))
        assertEquals(listOf("a"), trimmed(listOf("a"), 2))
    }
}

class EmojiTest {
    @Test fun jumbo() {
        assertTrue(isJumboEmoji("👍"))
        assertTrue(isJumboEmoji("❤️‍🔥 😂"))
        assertTrue(isJumboEmoji("👨‍👩‍👧"))
        assertFalse(isJumboEmoji("ок 👍"))
        assertFalse(isJumboEmoji("42"))
        assertFalse(isJumboEmoji("😀😀😀😀"))
        assertFalse(isJumboEmoji(""))
    }
}

class ThemesTest {
    private fun ratio(a: String, b: String): Double {
        val (x, y) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (x + 0.05) / (y + 0.05)
    }
    private fun variants() = THEMES.flatMap { listOf(Triple(it.id, it.light, false), Triple(it.id, it.dark, true)) }

    @Test fun sixteenThemes() {
        assertEquals(16, THEMES.size)
        assertEquals(16, THEMES.map { it.id }.toSet().size)
        val hex = Regex("^#[0-9a-f]{6}$")
        for (t in THEMES) {
            assertTrue(t.id, luminance(t.light.bg) > luminance(t.dark.bg))
            for (p in listOf(t.light, t.dark)) for (c in listOf(p.bg, p.side, p.line, p.text, p.muted, p.accent, p.onAccent, p.inBubble, p.out, p.outRead, p.mention, p.error))
                assertTrue("${t.id} $c", hex.matches(c))
        }
    }

    @Test fun readable() {
        for ((id, base, dark) in variants()) for (p in listOf(base, adjustContrast(base, Contrast.High, dark))) {
            assertTrue("$id text", ratio(p.text, p.bg) > 4.5)
            assertTrue("$id in bubble", ratio(p.text, p.inBubble) > 4.5)
            assertTrue("$id read bubble", ratio(p.text, p.outRead) > 4.5)
            assertTrue("$id muted", ratio(p.muted, p.bg) > 3)
            assertTrue("$id accent", ratio(p.accent, p.bg) > 3)
            assertTrue("$id badge", ratio(p.onAccent, p.accent) > 2.5)
            assertTrue("$id out bubble", ratio(p.text, p.out) > 4.5)
            assertTrue("$id mention", ratio(p.text, p.mention) > 4.5)
        }
    }

    @Test fun wallpapers() {
        val tg = themeById("telegram")
        assertTrue(tg.light.wallpaper != null && tg.dark.wallpaper != null)
        assertNotEquals(0L, adjustContrast(tg.light, Contrast.Soft, false).wallpaper!!.veil)
        assertNull(adjustContrast(themeById("zen").light, Contrast.Soft, false).wallpaper)
        assertSame(tg.light, withWallpaper(tg.light, "theme", false))
        assertNull(withWallpaper(tg.light, "none", false).wallpaper)
        assertTrue("#a8d5ff" in withWallpaper(themeById("zen").light, "sky", false).wallpaper!!.colors)
        assertEquals(tg.light.wallpaper, withWallpaper(tg.light, "unknown", false).wallpaper)
    }

    @Test fun fallbackAndOrder() {
        assertEquals("zen", themeById("nope").id)
        for (dark in listOf(false, true)) {
            val l = themesByLightness(dark).map { luminance((if (dark) it.dark else it.light).bg) }
            assertTrue(l.first() >= l.last())
        }
    }

    @Test fun mixes() {
        assertEquals("#000000", mix("#000000", "#ffffff", 0.0))
        assertEquals("#ffffff", mix("#000000", "#ffffff", 1.0))
        assertEquals("#808080", mix("#000000", "#ffffff", 0.5))
    }

    @Test fun contrastModes() {
        for ((_, p, dark) in variants()) {
            val base = ratio(p.text, p.bg)
            val soft = adjustContrast(p, Contrast.Soft, dark)
            val high = adjustContrast(p, Contrast.High, dark)
            assertTrue(ratio(soft.text, soft.bg) < base)
            assertTrue(ratio(high.text, high.bg) > base)
            assertSame(p, adjustContrast(p, Contrast.Normal, dark))
        }
    }
}

class SettingsTest {
    @Test fun zoomSteps() {
        assertEquals(1.1f, nextZoom(1f, 1))
        assertEquals(0.9f, nextZoom(1f, -1))
        assertEquals(1.5f, nextZoom(1.5f, 1))
        assertEquals(0.8f, nextZoom(0.8f, -1))
        assertEquals(1.1f, nextZoom(1.05f, 1))
        assertEquals(1f, nextZoom(1.05f, -1))
    }

    @Test fun jsonRoundTrip() {
        val s = Settings(
            hideMediaFromUserIds = listOf(1, 2), blockedForwards = listOf(BlockedSource("chat:-1", "Новости")),
            groupNotifyMode = GroupNotifyMode.All, contrast = Contrast.Soft, zoom = 1.25f, digestUnit = DigestUnit.Days,
            digestSeenFilter = SeenFilter.Unseen, theme = "telegram", wallpaper = "sky", filterChats = true,
            cacheLimitMb = 2048, keepMediaDays = 7,
        )
        assertEquals(s, Settings.fromJson(s.toJson()))
    }

    @Test fun badJsonGivesDefaults() {
        assertEquals(Settings(), Settings.fromJson("not json"))
        assertEquals(Settings(contrast = Contrast.High), Settings.fromJson("""{"contrast":"High","groupNotifyMode":"weird"}"""))
    }
}

class YouTubeTest {
    @Test fun urls() {
        assertTrue(isYouTubeUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(isYouTubeUrl("https://youtu.be/dQw4w9WgXcQ"))
        assertTrue(isYouTubeUrl("http://m.youtube.com/shorts/abc"))
        assertTrue(isYouTubeUrl("youtube.com/@channel"))
        assertFalse(isYouTubeUrl("https://notyoutube.com/watch"))
        assertFalse(isYouTubeUrl("https://example.com/?u=youtube.com"))
        assertFalse(isYouTubeUrl(null))
    }

    @Test fun ids() {
        val id = "dQw4w9WgXcQ"
        for (u in listOf(
            "https://www.youtube.com/watch?v=$id", "https://youtu.be/$id?si=abc", "youtube.com/watch?v=$id&t=10s",
            "https://m.youtube.com/watch?app=desktop&v=$id", "https://youtube.com/shorts/$id?feature=share", "youtu.be/$id",
            "https://www.youtube.com/live/$id", "https://www.youtube-nocookie.com/embed/$id", "https://music.youtube.com/watch?v=$id&list=RD",
        )) assertEquals(u, id, youTubeId(u))
        for (u in listOf(
            "https://www.youtube.com/@channel", "https://www.youtube.com/playlist?list=PL12345678901", "https://youtu.be/short",
            "https://example.com/watch?v=$id", "https://notyoutube.com/watch?v=$id", "https://www.youtube.com/watch?list=x#v=$id",
            "https://youtu.be/${id}x", null,
        )) assertNull(u, youTubeId(u))
    }

    private val a = "https://youtu.be/dQw4w9WgXcQ"
    private val b = "https://youtu.be/aaaaaaaaaaa"
    private fun links(vararg urls: String) = text(urls.joinToString(" "), *urls.mapIndexed { i, u ->
        ent(urls.take(i).sumOf { it.length + 1 }, u.length, TdApi.TextEntityTypeUrl())
    }.toTypedArray())
    private fun preview(url: String, title: String, type: TdApi.LinkPreviewType? = null) =
        TdApi.LinkPreview().apply { this.url = url; this.title = title; this.type = type }

    @Test fun videoInText() {
        val url = TdApi.TextEntityTypeUrl()
        assertEquals(a, youTubeVideo(text("смотри youtu.be/dQw4w9WgXcQ", ent(7, 20, url)))?.url)
        // Another link before it; a link behind a word.
        assertEquals(a, youTubeVideo(text("ya.ru тут", ent(0, 5, url), ent(6, 3, TdApi.TextEntityTypeTextUrl(a))))?.url)
        assertNull(youTubeVideo(text("ya.ru", ent(0, 5, url))))
        assertNull(youTubeVideo(text("просто текст")))
        assertNull(youTubeVideo(TdApi.MessageText()))
    }

    @Test fun videoFromTelegramsPreview() {
        val size = TdApi.PhotoSize().apply { width = 480; height = 360 }
        val player = TdApi.LinkPreviewTypeEmbeddedVideoPlayer().apply {
            thumbnail = TdApi.Photo().apply { sizes = arrayOf(size) }
            duration = 65
        }
        val v = youTubeVideo(links(a).apply { linkPreview = preview("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "Ролик", player) })!!
        assertEquals(listOf(a, "Ролик", 65, listOf(size)), listOf(v.url, v.title, v.duration, v.sizes))
        // Without a picture.
        val bare = youTubeVideo(links(a).apply { linkPreview = preview(a, "Ролик", TdApi.LinkPreviewTypeEmbeddedVideoPlayer()) })!!
        assertEquals("Ролик" to 0, bare.title to bare.sizes.size)
        // The previewed video, else the first one; a preview of some other site says nothing about the video.
        assertEquals("dQw4w9WgXcQ", youTubeVideo(links(a, b))?.id)
        assertEquals("aaaaaaaaaaa", youTubeVideo(links(a, b).apply { linkPreview = preview(b, "Второй") })?.id)
        assertEquals("", youTubeVideo(links(a).apply { linkPreview = preview("https://example.com", "Сайт") })?.title)
        // A channel, or a video behind a short link: only from Telegram.
        val channel = youTubeVideo(text("канал").apply { linkPreview = preview("https://www.youtube.com/@channel", "Канал") })!!
        assertEquals(null to "Канал", channel.id to channel.title)
    }

    @Test fun spoilersAreKept() {
        val m = text(a, ent(0, a.length, TdApi.TextEntityTypeUrl()), ent(0, a.length, TdApi.TextEntityTypeSpoiler()))
        assertNull(youTubeVideo(m))
        assertNull(youTubeVideo(m.apply { linkPreview = preview(a, "Ролик") }))
    }

    @Test fun hiddenPreviews() {
        fun body(o: RenderOptions) = renderContent(links(a), o) as MessageBody.Text
        assertEquals("dQw4w9WgXcQ" to false, body(RenderOptions(zen = false)).let { it.youTube?.id to it.previewHidden })
        // Where videos are hidden there is just the link, unless previews wait behind the button.
        assertNull(body(RenderOptions(zen = false, hideVideos = true)).youTube)
        assertNull(body(RenderOptions(zen = true)).youTube)
        assertEquals("dQw4w9WgXcQ" to true, body(RenderOptions(zen = false, hideVideos = true, hidePreviews = true)).let { it.youTube?.id to it.previewHidden })
        // Me 1, Anya 7 (the private chat has her id), Boris 8, groups -5 and -6.
        val zen = ZenView(object : ZenContext {
            override val myUserId = 1L
            override fun privateUserOf(chatId: Long) = maxOf(chatId, 0)
            override fun forwardSource(forwardInfo: TdApi.MessageForwardInfo?) = ""
        })
        fun hidden(chat: Long, from: Long, s: Settings) = (zen.view(TdApi.Message().apply {
            chatId = chat
            senderId = TdApi.MessageSenderUser(from)
            content = links(a)
        }, s) as MessageBody.Text).previewHidden
        val anya = Settings(hidePreviewsFromUserIds = listOf(7))
        assertEquals(listOf(true, true, true), listOf(hidden(7, 7, anya), hidden(-5, 7, anya), hidden(7, 1, anya)))
        assertEquals(listOf(false, false), listOf(hidden(-5, 8, anya), hidden(-5, 1, anya)))
        val group = Settings(hidePreviewsInChatIds = listOf(-5))
        assertEquals(listOf(true, false, false), listOf(hidden(-5, 8, group), hidden(-6, 8, group), hidden(7, 7, group)))
        val s = Settings(hidePreviewsFromUserIds = listOf(7), hidePreviewsInChatIds = listOf(-5))
        assertFalse(nothingHidden(s))
        assertTrue(nothingHidden(showEverything(s, includeIgnored = false)))
        assertEquals(s, Settings.fromJson(s.toJson()))
    }

    @Test fun durations() {
        assertEquals("0:07", durationText(7))
        assertEquals("4:05", durationText(245))
        assertEquals("1:02:03", durationText(3723))
    }
}

class SettingsMigrationTest {
    @Test fun oldSavesShowAllChats() {
        // Saved by 0.2.0–0.2.7 (no version): the filter, on by the old default, is turned off once.
        assertFalse(Settings.fromJson("""{"filterChats":true,"theme":"telegram"}""").filterChats)
        assertEquals("telegram", Settings.fromJson("""{"filterChats":true,"theme":"telegram"}""").theme)
        // Turned on again afterwards: it stays on.
        assertTrue(Settings.fromJson(Settings(filterChats = true).toJson()).filterChats)
        // Defaults: everything visible, nothing hidden.
        val d = Settings()
        assertFalse(d.filterChats)
        assertTrue(d.showChannels)
        assertTrue(nothingHidden(d))
        assertEquals(Contrast.Normal, d.contrast)
    }
}

class SeenTest {
    @Test fun onlyMessagesOnScreenAreSeen() {
        assertTrue(isSeen(offset = 0, size = 100, end = 1000, enough = 120))
        // Below the bottom edge: entirely, or a strip in the list's padding.
        assertFalse(isSeen(-100, 100, 1000, 120))
        assertFalse(isSeen(-90, 100, 1000, 120))
        assertTrue(isSeen(-50, 100, 1000, 120))
        // The same at the top edge.
        assertFalse(isSeen(990, 100, 1000, 120))
        assertFalse(isSeen(1000, 100, 1000, 120))
        // Taller than the screen: a good piece of it is enough.
        assertTrue(isSeen(-2000, 2500, 1000, 120))
        assertFalse(isSeen(-2400, 2500, 1000, 120))
    }
}

class ChatRulesTest {
    @Test fun choosingKeepsTheOtherLists() {
        val s = Settings(hideMediaFromUserIds = listOf(1), hideForwardsInChatIds = listOf(-5))
        val on = s.choose(ChatRule.HideMedia, people = true, ids = listOf(1, 2), on = true)
        assertEquals(s.copy(hideMediaFromUserIds = listOf(1, 2)), on)
        assertEquals(s, on.choose(ChatRule.HideMedia, people = true, ids = listOf(2), on = false))
        // Every rule writes to the list it reads.
        for (r in ChatRule.entries) {
            assertEquals(listOf(-7L), Settings().choose(r, false, listOf(-7), true).chatsOf(r))
            assertEquals(if (r.forPeople) listOf(7L) else emptyList(), Settings().choose(r, true, listOf(7), true).peopleOf(r))
        }
    }

    @Test fun rulesByKind() {
        assertEquals(listOf(ChatRule.HideMedia, ChatRule.HideForwards, ChatRule.HidePreviews), rulesFor(ChatKind.Private))
        assertEquals(ChatRule.entries, rulesFor(ChatKind.Group))
        assertFalse(ChatRule.ShowInList in rulesFor(ChatKind.Channel))
    }

    @Test fun summaries() {
        assertEquals("никого", chosenSummary(emptyList(), 0, 0, "никого"))
        assertEquals("Аня, Петя", chosenSummary(listOf("Аня", "Петя"), 0, 0, ""))
        assertEquals("Аня, Петя и ещё 3 · 2 группы · 1 канал", chosenSummary(listOf("Аня", "Петя", "В", "Г", "Д"), 2, 1, ""))
        assertEquals("5 групп", chosenSummary(emptyList(), 5, 0, ""))
    }
}

class AlbumTest {
    private fun m(id: Long, album: Long, content: TdApi.MessageContent = photo()) = msg(content).apply { this.id = id; mediaAlbumId = album }
    private fun rows(vararg list: TdApi.Message) = albumRows(list.toList()).map { r -> r.map { it.id } }

    @Test fun neighborsMakeOneRow() {
        assertEquals(emptyList<List<Long>>(), rows())
        assertEquals(listOf(listOf(9L), listOf(8L, 7L, 6L), listOf(5L)), rows(m(9, 0), m(8, 1), m(7, 1, video()), m(6, 1), m(5, 0)))
        // Two albums in a row; messages without an album never join.
        assertEquals(listOf(listOf(4L, 3L), listOf(2L, 1L)), rows(m(4, 2), m(3, 2), m(2, 1), m(1, 1)))
        assertEquals(listOf(listOf(2L), listOf(1L)), rows(m(2, 0), m(1, 0)))
        // Files sent together stay separate messages.
        assertEquals(listOf(listOf(2L), listOf(1L)), rows(m(2, 5, TdApi.MessageDocument()), m(1, 5, TdApi.MessageDocument())))
    }

    @Test fun mainMessage() {
        assertEquals(1L, albumMain(listOf(m(3, 1), m(2, 1), m(1, 1))).id)
        assertEquals(2L, albumMain(listOf(m(3, 1), m(2, 1, photo("подпись")), m(1, 1))).id)
    }

    @Test fun grid() {
        assertEquals(listOf(2), mosaic(listOf(0.75f, 0.75f)))
        assertEquals(listOf(1, 2), mosaic(listOf(1.5f, 1.5f, 1.5f)))
        assertEquals(listOf(3), mosaic(listOf(0.75f, 0.75f, 0.75f)))
        for (n in 1..10) for (r in listOf(0.6f, 1f, 1.8f)) {
            val rows = mosaic(List(n) { r })
            assertEquals(n, rows.sum())
            assertTrue(rows.all { it in 1..3 })
        }
        assertEquals(emptyList<Int>(), mosaic(emptyList()))
        assertEquals(1f, tileRatio(0, 0))
        assertEquals(1.8f, tileRatio(5000, 100))
    }

    @Test fun hidden() {
        assertEquals("[фото] ×2 [видео]", hiddenAlbumLabel(listOf("[фото]", "[видео]", "[фото]")))
        assertEquals("[фото]", hiddenAlbumLabel(listOf("[фото]")))
    }
}

class CacheTest {
    @Test fun slider() {
        assertEquals("500 МБ", cacheLimitLabel(500))
        assertEquals("1 ГБ", cacheLimitLabel(1024))
        assertEquals("20 ГБ", cacheLimitLabel(20480))
        assertEquals("без ограничения", cacheLimitLabel(0))
        for ((i, mb) in CACHE_LIMITS_MB.withIndex()) assertEquals(i, cacheLimitStep(mb))
        assertEquals(CACHE_LIMITS_MB.indexOf(5120), cacheLimitStep(4000))
        assertEquals(CACHE_LIMITS_MB.lastIndex, cacheLimitStep(1_000_000))
    }

    @Test fun nothingIsDeletedWithoutLimits() {
        assertNull(cleanupRequest(0, 0))
        assertEquals(0, Settings().cacheLimitMb)
        assertEquals(0, Settings().keepMediaDays)
    }

    @Test fun limits() {
        // -1 would mean TDLib's own defaults (100 MB, 23 hours), so the other limit is always written out.
        val size = cleanupRequest(1024, 0)!!
        assertEquals(1_073_741_824L, size.size)
        assertEquals(Int.MAX_VALUE, size.ttl)
        val age = cleanupRequest(0, 7)!!
        assertEquals(7 * 86_400, age.ttl)
        assertTrue(age.size > 1L shl 60)
        for (r in listOf(size, age)) {
            assertEquals(Int.MAX_VALUE, r.count)
            assertTrue(r.immunityDelay > 0)
            assertEquals(0, r.fileTypes.size)
        }
    }

    @Test fun usage() {
        fun part(type: TdApi.FileType, size: Long) = TdApi.StorageStatisticsByFileType(type, size, 1)
        val s = TdApi.StorageStatistics(
            0, 0,
            arrayOf(TdApi.StorageStatisticsByChat(0, 0, 0, arrayOf(
                part(TdApi.FileTypePhoto(), 10), part(TdApi.FileTypeVideo(), 100), part(TdApi.FileTypeDocument(), 1000),
                part(TdApi.FileTypeSticker(), 5), part(TdApi.FileTypeProfilePhoto(), 2),
            ))),
        )
        assertEquals(CacheUsage(1110, 7), cacheUsage(s))
        assertEquals(1117, cacheUsage(s).total)
    }
}
