package de.danil.zenchat.core

import org.drinkless.tdlib.TdApi

/** Styling entities, applied as nested wrappers; the rest are left as text. */
sealed interface Style {
    data object Bold : Style
    data object Italic : Style
    data object Underline : Style
    data object Strike : Style
    data object Spoiler : Style
    data object Code : Style
    data object Pre : Style
    data object Quote : Style
    data object Mention : Style
    data class Link(val url: String) : Style
    data class MentionUser(val userId: Long) : Style
}

/** A run of text with the same set of styles. Offsets are UTF-16 units, like TDLib's and Kotlin strings. */
data class Segment(val text: String, val styles: List<Style>)

private val SCHEME = Regex("^[a-z][a-z0-9+.-]*:", RegexOption.IGNORE_CASE)

private fun styleOf(e: TdApi.TextEntity, text: String): Style? {
    fun slice() = text.substring(e.offset.coerceIn(0, text.length), (e.offset + e.length).coerceIn(0, text.length))
    return when (val t = e.type) {
        is TdApi.TextEntityTypeBold -> Style.Bold
        is TdApi.TextEntityTypeItalic -> Style.Italic
        is TdApi.TextEntityTypeUnderline -> Style.Underline
        is TdApi.TextEntityTypeStrikethrough -> Style.Strike
        is TdApi.TextEntityTypeSpoiler -> Style.Spoiler
        is TdApi.TextEntityTypeCode -> Style.Code
        is TdApi.TextEntityTypePre, is TdApi.TextEntityTypePreCode -> Style.Pre
        is TdApi.TextEntityTypeBlockQuote, is TdApi.TextEntityTypeExpandableBlockQuote -> Style.Quote
        is TdApi.TextEntityTypeTextUrl -> if (t.url.isNullOrEmpty()) null else Style.Link(t.url)
        is TdApi.TextEntityTypeUrl -> slice().let { u -> Style.Link(if (SCHEME.containsMatchIn(u)) u else "https://$u") }
        is TdApi.TextEntityTypeEmailAddress -> Style.Link("mailto:${slice()}")
        is TdApi.TextEntityTypeMention -> Style.Mention
        is TdApi.TextEntityTypeMentionName -> if (t.userId != 0L) Style.MentionUser(t.userId) else null
        else -> null
    }
}

/** Splits text into runs at every entity boundary; each run lists the styles covering it, outer ones first. */
fun segments(text: String, entities: Array<TdApi.TextEntity>?): List<Segment> {
    val styled = (entities ?: emptyArray())
        .mapNotNull { e -> styleOf(e, text)?.let { e to it } }
        .filter { it.first.length > 0 }
        // Outer (earlier, longer) entities first so wrappers nest in a stable order.
        .sortedWith(compareBy<Pair<TdApi.TextEntity, Style>> { it.first.offset }.thenByDescending { it.first.length })
    if (styled.isEmpty()) return if (text.isEmpty()) emptyList() else listOf(Segment(text, emptyList()))
    val cuts = sortedSetOf(0, text.length)
    for ((e, _) in styled) {
        cuts += minOf(e.offset, text.length)
        cuts += minOf(e.offset + e.length, text.length)
    }
    val points = cuts.toList()
    val out = mutableListOf<Segment>()
    for (i in 0 until points.size - 1) {
        val from = points[i]
        val to = points[i + 1]
        if (from == to) continue
        val styles = styled.filter { (e, _) -> e.offset <= from && e.offset + e.length >= to }.map { it.second }
        out += Segment(text.substring(from, to), styles)
    }
    return out
}

private val NON_SPACE = Regex("\\S")

/** Text for previews and notifications: spoilers become ▒ so they don't leak. */
fun maskSpoilers(text: String, entities: Array<TdApi.TextEntity>?): String {
    if (entities?.any { it.type is TdApi.TextEntityTypeSpoiler } != true) return text
    return segments(text, entities).joinToString("") { s ->
        if (Style.Spoiler in s.styles) s.text.replace(NON_SPACE, "▒") else s.text
    }
}

/** Markdown markers the composer understands (TDLib's parseMarkdown), for the formatting buttons. */
object Markers {
    const val BOLD = "**"
    const val ITALIC = "__"
    const val STRIKE = "~~"
    const val SPOILER = "||"
    const val CODE = "`"
}

data class Wrapped(val text: String, val start: Int, val end: Int)

/** Wraps the selection [start, end) in a marker; returns the new text and selection. */
fun wrapSelection(text: String, start: Int, end: Int, marker: String): Wrapped {
    val inner = text.substring(start, end)
    return Wrapped(
        text.substring(0, start) + marker + inner + marker + text.substring(end),
        start + marker.length,
        end + marker.length,
    )
}
