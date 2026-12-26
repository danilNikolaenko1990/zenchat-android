package de.danil.zenchat.ui

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import coil3.compose.AsyncImage
import de.danil.zenchat.core.attachmentsTitle
import de.danil.zenchat.core.fileSizeText
import de.danil.zenchat.core.plural
import de.danil.zenchat.core.sharedText
import de.danil.zenchat.td.Attachment
import de.danil.zenchat.td.SendResult
import de.danil.zenchat.td.readAttachment
import de.danil.zenchat.td.share
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** What another app shares, and what is chosen for it on the screen: kept here, it outlives a turn of the phone. */
@Stable
class Shared(val uris: List<Uri>, text: String) {
    val text = TextFieldState(text)
    /** The files with their names and sizes; null until they are read. */
    var items by mutableStateOf<List<Attachment>?>(if (uris.isEmpty()) emptyList() else null)
    var chosen by mutableStateOf<List<Long>>(emptyList())
    var asFiles by mutableStateOf(false)
    var sending by mutableStateOf(false)
    var errors by mutableStateOf<List<String>>(emptyList())
}

/** The files and the text of a "share" intent; null if it's another one, both empty if there is nothing to send. */
fun sharedFrom(intent: Intent): Shared? {
    val streams = when (intent.action) {
        Intent.ACTION_SEND -> listOf(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> return null
    }
    // Only what the other app itself hands over: a path (file://) could name ZenChat's own private files.
    val uris = streams.filterNotNull().filter { it.scheme == ContentResolver.SCHEME_CONTENT }.distinct()
    // With files the subject is just their name or "Фото".
    val subject = if (uris.isEmpty()) intent.getStringExtra(Intent.EXTRA_SUBJECT) else null
    return Shared(uris, sharedText(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(), subject))
}

/** "Поделиться" from another app, like in Telegram: pick one or more chats or contacts, change the text, send. */
@Composable
fun ShareScreen(shared: Shared) {
    fun close() {
        if (Nav.share === shared) Nav.share = null
    }
    BackHandler(onBack = ::close)
    val context = LocalContext.current.applicationContext
    LaunchedEffect(shared) {
        if (shared.items == null) shared.items = shared.uris.map { readAttachment(context, it) }
    }
    val items = shared.items
    val pictures = !items.isNullOrEmpty() && items.all { it.isImage }
    val chosen = shared.chosen

    fun send() {
        val files = shared.items ?: return
        val targets = shared.chosen
        val text = shared.text.text.toString().trim()
        if (shared.sending || targets.isEmpty() || (files.isEmpty() && text.isEmpty())) return
        shared.sending = true
        shared.errors = emptyList()
        // In the app's scope: closing the screen must not stop the sending.
        app.scope.launch(Dispatchers.Main) {
            val result = try {
                store.share(context, targets, files, shared.asFiles, text)
            } catch (e: Exception) {
                SendResult(0, listOf(e.message ?: e.javaClass.simpleName), targets)
            } finally {
                shared.sending = false
            }
            val open = Nav.share === shared
            if (result.errors.isNotEmpty()) {
                shared.errors = result.errors
                // Only the chats that got nothing stay chosen, to retry or drop them.
                shared.chosen = result.failed
                if (!open) Toast.makeText(context, "Не отправлено: ${result.errors.joinToString("; ")}", Toast.LENGTH_LONG).show()
            } else if (open) {
                if (targets.size == 1) Nav.openChat(targets[0])
                else Toast.makeText(context, "Отправляется в ${targets.size} ${plural(targets.size.toLong(), "чат", "чата", "чатов")}", Toast.LENGTH_SHORT).show()
                close()
            }
        }
    }

    // The empty pointerInput keeps touches from going through to what is below.
    Column(Modifier.fillMaxSize().background(zen.bg).pointerInput(Unit) {}.statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconText("←", onClick = ::close)
            Text(
                if (shared.uris.isEmpty()) "Отправить текст" else attachmentsTitle(shared.uris.size, pictures && !shared.asFiles),
                color = zen.text, fontWeight = FontWeight.SemiBold, fontSize = 18.sp,
            )
            if (chosen.isNotEmpty()) Text(" · выбрано ${chosen.size}", color = zen.muted)
        }
        if (!items.isNullOrEmpty()) LazyRow(
            Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(items, key = { it.uri.toString() }) { a ->
                if (a.isImage) AsyncImage(a.uri, a.name, Modifier.size(56.dp).chip(zen.inBubble, 8.dp), contentScale = ContentScale.Crop)
                else Column(Modifier.widthIn(max = 220.dp).chip(zen.inBubble, 8.dp).padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Text("📄 ${a.name}", color = zen.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(fileSizeText(a.size), color = zen.muted, fontSize = 12.sp)
                }
            }
        }
        ChatPicker(chosen) { if (!shared.sending) shared.chosen = it }
        if (shared.errors.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text("Не отправлено:", color = zen.error)
            shared.errors.take(5).forEach { Text(it, color = zen.error, fontSize = 13.sp) }
        }
        HorizontalDivider(color = zen.line)
        if (pictures) Box(Modifier.padding(horizontal = 4.dp)) {
            CheckRow(shared.asFiles, "Отправить файлом, без сжатия") { shared.asFiles = it }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f).chip(zen.inBubble, 18.dp).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (shared.text.text.isEmpty()) Text(if (shared.uris.isEmpty()) "Сообщение" else "Добавить подпись…", color = zen.muted, fontSize = 16.sp)
                BasicTextField(
                    shared.text, textStyle = TextStyle(color = zen.text, fontSize = 16.sp), cursorBrush = SolidColor(zen.accent),
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = ::send,
                enabled = chosen.isNotEmpty() && !shared.sending && items != null && (items.isNotEmpty() || shared.text.text.isNotBlank()),
            ) { Text(if (shared.sending) "Отправка…" else if (chosen.size > 1) "Отправить в ${chosen.size}" else "Отправить") }
        }
    }
}
