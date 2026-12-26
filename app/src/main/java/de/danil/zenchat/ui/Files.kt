package de.danil.zenchat.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import de.danil.zenchat.core.fileSizeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.io.File

/** The file as TDLib knows it now: a message keeps the state it came with, progress arrives in updates. */
@Composable
private fun rememberFile(file: TdApi.File): TdApi.File {
    var now by remember(file.id) { mutableStateOf(file) }
    LaunchedEffect(file.id) {
        store.updates
            .onSubscription { runCatching { store.send(TdApi.GetFile(file.id)) }.getOrNull()?.let { emit(TdApi.UpdateFile(it)) } }
            .collect { u -> if (u is TdApi.UpdateFile && u.file.id == file.id) now = u.file }
    }
    return now
}

private fun sizeOf(f: TdApi.File) = if (f.size > 0) f.size else f.expectedSize

private fun part(done: Long, f: TdApi.File): Float = sizeOf(f).let { if (it > 0) (done.toFloat() / it).coerceIn(0f, 1f) else 0f }

/** Stops sending: a message that isn't sent yet simply disappears, like in Telegram. */
private fun cancelSending(m: TdApi.Message, context: Context) {
    app.scope.launch(Dispatchers.Main) {
        runCatching { store.send(TdApi.DeleteMessages(m.chatId, longArrayOf(m.id), true)) }
            .onFailure { Toast.makeText(context, "Не отменено: ${it.message}", Toast.LENGTH_SHORT).show() }
    }
}

/** Over a picture being sent: how much is uploaded; a tap cancels it. */
@Composable
fun UploadBadge(m: TdApi.Message, file: TdApi.File, modifier: Modifier = Modifier) {
    if (m.sendingState !is TdApi.MessageSendingStatePending) return
    val context = LocalContext.current
    val now = rememberFile(file)
    if (now.remote?.isUploadingActive != true) return
    Text(
        "✕ ${(part(now.remote.uploadedSize, now) * 100).toInt()}%", color = Color.White, fontSize = 13.sp,
        modifier = modifier.padding(6.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x99000000))
            .clickable { cancelSending(m, context) }.padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/**
 * A file in a bubble, like in Telegram: a tap downloads it, then opens it in another app; the circle shows the
 * progress of sending or downloading, and a tap meanwhile cancels that.
 */
@Composable
fun FileView(m: TdApi.Message, doc: TdApi.Document) {
    val context = LocalContext.current
    val file = rememberFile(doc.document)
    val sending = m.sendingState is TdApi.MessageSendingStatePending
    val uploading = sending && file.remote?.isUploadingActive == true
    val downloading = file.local?.isDownloadingActive == true
    val path = remember(file) { file.local?.takeIf { it.isDownloadingCompleted }?.path?.takeIf { it.isNotEmpty() && File(it).exists() } }
    val done = if (uploading) file.remote.uploadedSize else file.local?.downloadedSize ?: 0
    val busy = uploading || downloading
    Row(
        Modifier.widthIn(min = 180.dp).clip(RoundedCornerShape(10.dp)).clickable {
            when {
                uploading -> cancelSending(m, context)
                downloading -> store.post(TdApi.CancelDownloadFile(file.id, false))
                path != null -> openFile(context, path, doc.mimeType)
                else -> store.post(TdApi.DownloadFile(file.id, 16, 0, 0, false))
            }
        }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(zen.accent), contentAlignment = Alignment.Center) {
            if (busy) CircularProgressIndicator(
                progress = { part(done, file) }, modifier = Modifier.size(38.dp), color = zen.onAccent,
                trackColor = zen.onAccent.copy(alpha = 0.25f), strokeWidth = 2.5.dp,
            )
            Text(if (busy) "✕" else if (path != null || sending) "📄" else "↓", color = zen.onAccent, fontSize = 18.sp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(doc.fileName.orEmpty().ifEmpty { "Файл" }, color = zen.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val size = fileSizeText(sizeOf(file))
            Text(if (busy) "${fileSizeText(done).ifEmpty { "0" }} из $size" else size, color = zen.muted, fontSize = 13.sp)
        }
    }
}

/** Opens a downloaded file in the app the phone has for it. */
fun openFile(context: Context, path: String, mime: String?) {
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(path))
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime.orEmpty().ifEmpty { "application/octet-stream" })
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (e: ActivityNotFoundException) {
        say("Нет приложения, которое открывает такие файлы")
    } catch (e: Exception) {
        say("Файл не открылся: ${e.message}")
    }
}
