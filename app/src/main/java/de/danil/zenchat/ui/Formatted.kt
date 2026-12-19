package de.danil.zenchat.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import de.danil.zenchat.core.Style
import de.danil.zenchat.core.segments
import org.drinkless.tdlib.TdApi

/** Message text with Telegram formatting: bold, italic, spoilers (tap to reveal), code, quotes, links, mentions. */
@Composable
fun Formatted(
    text: String,
    entities: Array<TdApi.TextEntity>?,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 16.sp,
    color: Color = zen.text,
) {
    var revealed by rememberSaveable(text) { mutableStateOf(false) }
    val accent = zen.accent
    val muted = zen.muted
    val annotated = buildFormatted(text, entities, accent, muted, revealed) { revealed = true }
    Text(annotated, modifier = modifier, color = color, fontSize = fontSize, lineHeight = fontSize * 1.3f)
}

fun buildFormatted(
    text: String,
    entities: Array<TdApi.TextEntity>?,
    accent: Color,
    muted: Color,
    revealed: Boolean,
    reveal: () -> Unit,
): AnnotatedString = buildAnnotatedString {
    for (seg in segments(text, entities)) {
        var span = SpanStyle()
        var link: LinkAnnotation? = null
        var hidden = false
        for (st in seg.styles) {
            span = when (st) {
                Style.Bold -> span.merge(SpanStyle(fontWeight = FontWeight.Bold))
                Style.Italic -> span.merge(SpanStyle(fontStyle = FontStyle.Italic))
                Style.Underline -> span.merge(SpanStyle(textDecoration = TextDecoration.Underline))
                Style.Strike -> span.merge(SpanStyle(textDecoration = TextDecoration.LineThrough))
                Style.Code, Style.Pre -> span.merge(SpanStyle(fontFamily = FontFamily.Monospace, background = muted.copy(alpha = 0.15f)))
                Style.Quote -> span.merge(SpanStyle(fontStyle = FontStyle.Italic, background = accent.copy(alpha = 0.08f)))
                Style.Mention, is Style.MentionUser -> span.merge(SpanStyle(color = accent))
                is Style.Link -> {
                    link = LinkAnnotation.Url(st.url, TextLinkStyles(SpanStyle(color = accent, textDecoration = TextDecoration.Underline)))
                    span
                }
                Style.Spoiler -> {
                    hidden = !revealed
                    if (revealed) span.merge(SpanStyle(background = muted.copy(alpha = 0.18f))) else span
                }
            }
        }
        if (hidden) {
            withLink(LinkAnnotation.Clickable("spoiler") { reveal() }) {
                withStyle(span.merge(SpanStyle(color = Color.Transparent, background = muted))) { append(seg.text) }
            }
        } else if (link != null) {
            withLink(link) { withStyle(span) { append(seg.text) } }
        } else {
            withStyle(span) { append(seg.text) }
        }
    }
}
