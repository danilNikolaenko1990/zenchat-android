package de.danil.zenchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import de.danil.zenchat.core.attachmentsTitle
import de.danil.zenchat.core.fileSizeText
import de.danil.zenchat.td.Attachment

/** What is picked and about to be sent; [asFiles]: pictures too go as files, without compression. */
data class AttachDraft(val items: List<Attachment>, val asFiles: Boolean) {
    /** Everything picked can go as photos, so there is a choice. */
    val pictures get() = items.isNotEmpty() && items.all { it.isImage }
}

/** What to attach: pictures from the gallery, any files, or what is in the clipboard ([onPaste], if there is anything). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachMenu(onPhotos: () -> Unit, onFiles: () -> Unit, onPaste: (() -> Unit)?, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, containerColor = zen.bg) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            MenuItem("🖼  Фото из галереи") { onClose(); onPhotos() }
            MenuItem("📄  Файл") { onClose(); onFiles() }
            if (onPaste != null) MenuItem("📋  Вставить из буфера обмена") { onClose(); onPaste() }
        }
    }
}

/**
 * Before sending, like in Telegram: the picked pictures or files (any can be dropped, more can be added), a caption,
 * and for pictures the choice between compressed photos and files as they are. The caption starts with the text already
 * typed in the chat and goes back there ([onClose]) when nothing is sent.
 */
@Composable
fun AttachScreen(
    draft: AttachDraft, chatTitle: String, error: String?, typed: TextFieldValue,
    onChange: (AttachDraft) -> Unit, onAdd: () -> Unit, onSend: (caption: String) -> Unit, onClose: (typed: TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
) {
    val caption = remember { TextFieldState(typed.text, typed.selection) }
    fun close() = onClose(TextFieldValue(caption.text.toString(), caption.selection))
    BackHandler(onBack = ::close)
    val asPhotos = draft.pictures && !draft.asFiles
    fun drop(a: Attachment) = (draft.items - a).let { if (it.isEmpty()) close() else onChange(draft.copy(items = it)) }
    // The empty pointerInput keeps touches from going through to the chat below.
    Column(modifier.fillMaxSize().background(zen.bg).pointerInput(Unit) {}.statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconText("←", onClick = ::close)
            Column(Modifier.weight(1f)) {
                Text(attachmentsTitle(draft.items.size, asPhotos), color = zen.text, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                Text(chatTitle, color = zen.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconText("＋", onClick = onAdd)
        }
        HorizontalDivider(color = zen.line)
        if (asPhotos) {
            val single = draft.items.size == 1
            LazyVerticalGrid(
                if (single) GridCells.Fixed(1) else GridCells.Adaptive(110.dp), Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(draft.items, key = { it.uri.toString() }) { a ->
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(zen.muted.copy(alpha = 0.12f))) {
                        AsyncImage(a.uri, a.name, Modifier.fillMaxSize(), contentScale = if (single) ContentScale.Fit else ContentScale.Crop)
                        Text(
                            "✕", color = Color.White, fontSize = 14.sp,
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).clip(CircleShape).background(Color(0x99000000))
                                .clickable { drop(a) }.padding(horizontal = 9.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 6.dp)) {
            items(draft.items, key = { it.uri.toString() }) { a ->
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).chip(zen.inBubble, 8.dp), contentAlignment = Alignment.Center) {
                        if (a.isImage) AsyncImage(a.uri, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Text("📄", fontSize = 22.sp)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.name, color = zen.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(fileSizeText(a.size), color = zen.muted, fontSize = 13.sp)
                    }
                    IconText("✕") { drop(a) }
                }
            }
        }
        error?.let { Text(it, color = zen.error, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) }
        HorizontalDivider(color = zen.line)
        if (draft.pictures) Box(Modifier.padding(horizontal = 4.dp)) {
            CheckRow(draft.asFiles, "Отправить файлом, без сжатия") { onChange(draft.copy(asFiles = it)) }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f).padding(vertical = 2.dp).chip(zen.inBubble, 18.dp).padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (caption.text.isEmpty()) Text("Добавить подпись…", color = zen.muted, fontSize = 16.sp)
                BasicTextField(
                    caption, textStyle = TextStyle(color = zen.text, fontSize = 16.sp), cursorBrush = SolidColor(zen.accent),
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(zen.accent).clickable { onSend(caption.text.toString()) },
                contentAlignment = Alignment.Center,
            ) { Text("➤", color = zen.onAccent, fontSize = 20.sp) }
        }
    }
}
