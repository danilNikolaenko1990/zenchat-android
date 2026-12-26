package de.danil.zenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.danil.zenchat.core.ChatKind
import de.danil.zenchat.core.normalize
import org.drinkless.tdlib.TdApi

/** Somewhere to send to: a chat, or a contact without one yet ([id] is the user's then, see ensureChat). */
private class Target(val id: Long, val title: String, val photo: TdApi.File?, val note: String, search: String = "") {
    val search = normalize("$title $search")
}

/**
 * Where to send, one or more: "Избранное", the chats of the main list in its order, the other chats, then contacts
 * never written to. Channels are left out (posting there is not for me).
 */
@Composable
fun ColumnScope.ChatPicker(chosen: List<Long>, onChosen: (List<Long>) -> Unit) {
    val chats by store.chats.collectAsStateWithLifecycle()
    val usersVersion by store.usersVersion.collectAsStateWithLifecycle()
    val settings = LocalSettings.current
    var query by remember { mutableStateOf("") }
    // TDLib sends every contact's data before answering, so their names are known by then.
    var contacts by remember { mutableStateOf<List<Long>>(emptyList()) }
    LaunchedEffect(Unit) {
        contacts = runCatching { store.send(TdApi.GetContacts()).userIds.toList() }.getOrElse { store.contacts().map { it.id } }
    }

    val targets = remember(chats, contacts, usersVersion, settings) {
        val me = store.myUserId
        val all = chats.filter { it.kind != ChatKind.Channel && it.id != me }
        val (main, rest) = all.partition { store.isVisible(it, settings) }
        val known = all.mapTo(HashSet()) { it.id }
        buildList {
            if (me != 0L) add(Target(me, "Избранное", store.user(me)?.profilePhoto?.small, "", store.userName(me)))
            (main + rest).mapTo(this) {
                Target(it.id, it.title, it.photo, if (it.kind == ChatKind.Group) "группа" else "", store.username(it.userId).orEmpty())
            }
            contacts.filter { it != me && it !in known }.distinct()
                .map { Target(it, store.userName(it), store.user(it)?.profilePhoto?.small, "контакт", store.username(it).orEmpty()) }
                .sortedBy { it.search }.let(::addAll)
        }
    }
    val q = normalize(query.trim())
    // Chosen ones stay on top, so they don't get lost while searching.
    val (on, off) = targets.partition { it.id in chosen }
    val shown = on + off.filter { q.isEmpty() || it.search.contains(q) }

    SearchField(query, "Кому: поиск чата, группы или контакта") { query = it }
    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
        items(shown, key = { it.id }) { t ->
            val picked = t.id in chosen
            Row(
                Modifier.fillMaxWidth().background(if (picked) zen.out else zen.bg)
                    .clickable { onChosen(if (picked) chosen - t.id else chosen + t.id) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(t.id, t.title, t.photo, 40.dp)
                Spacer(Modifier.width(10.dp))
                Text(t.title, color = zen.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (t.note.isNotEmpty()) Text("${t.note} ", color = zen.muted, fontSize = 13.sp)
                Text(if (picked) "✓" else "", color = zen.accent, fontSize = 18.sp)
            }
        }
        if (shown.isEmpty()) item { Text("Ничего не найдено", color = zen.muted, modifier = Modifier.padding(16.dp)) }
    }
}
