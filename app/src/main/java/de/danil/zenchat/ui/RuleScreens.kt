package de.danil.zenchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.danil.zenchat.core.ChatKind
import de.danil.zenchat.core.ChatRule
import de.danil.zenchat.core.chatsOf
import de.danil.zenchat.core.choose
import de.danil.zenchat.core.chosenSummary
import de.danil.zenchat.core.normalize
import de.danil.zenchat.core.peopleOf
import de.danil.zenchat.core.rulesFor
import de.danil.zenchat.td.ChatSummary
import org.drinkless.tdlib.TdApi

/** The texts of a rule's own screen. */
private class RuleTexts(val title: String, val hint: String, val none: String)

private fun textsOf(rule: ChatRule) = when (rule) {
    ChatRule.HideMedia -> RuleTexts(
        "Скрывать медиа", "У этих людей и в этих чатах медиа заменяются подписью вроде «[фото]».", "никого",
    )
    ChatRule.HideForwards -> RuleTexts(
        "Скрывать репосты", "У этих людей и в этих чатах вместо репостов — строка «↪ репост».", "никого",
    )
    ChatRule.HidePreviews -> RuleTexts(
        "Скрывать превью YouTube",
        "У этих людей и в этих чатах вместо превью видео — кнопка «Показать превью». Пока её не нажали, ничего не загружается.", "никого",
    )
    ChatRule.MuteMedia -> RuleTexts(
        "Приглушать фото", "В этих чатах фото приглушены всегда, при любых цветах.", "нигде",
    )
    ChatRule.ShowInList -> RuleTexts(
        "Видимые группы", "Эти группы остаются в списке, когда включено «Только контакты и выбранные группы».", "ни одной",
    )
}

/** Someone or something that can be in a list. */
private class Entry(val id: Long, val title: String, val note: String, val photo: TdApi.File?)

private fun personEntry(id: Long) =
    Entry(id, store.userName(id), store.username(id)?.let { "@$it" }.orEmpty(), store.user(id)?.profilePhoto?.small)

private fun chatEntry(c: ChatSummary) = Entry(c.id, c.title, if (c.kind == ChatKind.Channel) "канал" else "", c.photo)

private fun chatEntry(id: Long) = store.chat(id)?.let(::chatEntry) ?: Entry(id, "Недоступный чат", "", null)

/** A settings row that leads to another screen: what it is, what is chosen now, "›". */
@Composable
fun NavRow(label: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = zen.text)
            Text(value, color = zen.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("›", color = zen.muted, fontSize = 24.sp, modifier = Modifier.padding(horizontal = 10.dp))
    }
}

/** The row of a rule's list, with a summary of who is in it. */
@Composable
fun RuleRow(rule: ChatRule, label: String, onClick: () -> Unit) {
    val s = LocalSettings.current
    // Names and chat kinds may come after the screen is drawn.
    store.usersVersion.collectAsStateWithLifecycle().value
    store.chats.collectAsStateWithLifecycle().value
    val chats = s.chatsOf(rule).map(::chatEntry)
    val none = textsOf(rule).none
    val summary = if (rule.forPeople) {
        val channels = s.chatsOf(rule).count { store.chat(it)?.kind == ChatKind.Channel }
        chosenSummary(s.peopleOf(rule).map { store.userName(it) }, chats.size - channels, channels, none)
    } else chosenSummary(chats.map { it.title }, 0, 0, none)
    NavRow(label, summary, onClick)
}

@Composable
private fun ListScreen(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(zen.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconText("←", onClick = onBack)
            Text(
                title, color = zen.text, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            action()
        }
        HorizontalDivider(color = zen.line)
        content()
    }
}

@Composable
private fun EntryRow(e: Entry, modifier: Modifier = Modifier, end: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(e.id, e.title, e.photo, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.title, color = zen.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (e.note.isNotEmpty()) Text(e.note, color = zen.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        end()
    }
}

@Composable
private fun Note(text: String) = Text(text, color = zen.muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

/** The screen of one rule: only what is chosen, each with "✕", and "Добавить" for the rest. */
@Composable
fun RuleScreen(rule: ChatRule, onClose: () -> Unit) {
    var adding by remember { mutableStateOf(false) }
    if (adding) {
        AddScreen(rule) { adding = false }
        return
    }
    val s = LocalSettings.current
    store.usersVersion.collectAsStateWithLifecycle().value
    store.chats.collectAsStateWithLifecycle().value
    var confirmClear by remember { mutableStateOf(false) }
    val texts = textsOf(rule)
    val people = s.peopleOf(rule).map(::personEntry).sortedBy { normalize(it.title) }
    val chats = s.chatsOf(rule).map { chatEntry(it) }.sortedBy { normalize(it.title) }

    fun LazyListScope.section(title: String, entries: List<Entry>, ofPeople: Boolean) {
        if (entries.isEmpty()) return
        item(key = title) { Note("$title · ${entries.size}") }
        items(entries, key = { "$title${it.id}" }) { e ->
            EntryRow(e) { IconText("✕") { app.settings.update { it.choose(rule, ofPeople, listOf(e.id), on = false) } } }
        }
    }

    ListScreen(texts.title, onClose) {
        LazyColumn(Modifier.fillMaxSize()) {
            item(key = "hint") { Note(texts.hint) }
            item(key = "add") {
                Text(
                    "+ Добавить", color = zen.accent, fontWeight = FontWeight.Medium,
                    modifier = Modifier.fillMaxWidth().clickable { adding = true }.padding(16.dp),
                )
            }
            if (people.isEmpty() && chats.isEmpty()) item(key = "empty") { Note("Список пуст") }
            section("Контакты", people, ofPeople = true)
            section(if (rule.forChannels) "Группы и каналы" else "Группы", chats, ofPeople = false)
            if (people.size + chats.size > 1) item(key = "clear") {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (confirmClear) {
                        Text("Убрать всех из списка?", color = zen.text, modifier = Modifier.padding(horizontal = 8.dp))
                        SmallButton("Убрать", danger = true) {
                            app.settings.update { st ->
                                st.choose(rule, true, st.peopleOf(rule), on = false).let { it.choose(rule, false, it.chatsOf(rule), on = false) }
                            }
                            confirmClear = false
                        }
                        SmallButton("Отмена") { confirmClear = false }
                    } else SmallButton("Очистить список", danger = true) { confirmClear = true }
                }
            }
        }
    }
}

/** Everyone who can be chosen, with search; a tap applies at once. */
@Composable
private fun AddScreen(rule: ChatRule, onClose: () -> Unit) {
    val s = LocalSettings.current
    val chats by store.chats.collectAsStateWithLifecycle()
    val usersVersion by store.usersVersion.collectAsStateWithLifecycle()
    // The full contact list; TDLib sends every user's data before answering, so names are known by then.
    var contacts by remember { mutableStateOf<List<Long>?>(null) }
    LaunchedEffect(Unit) {
        if (rule.forPeople) contacts = runCatching { store.send(TdApi.GetContacts()).userIds.toList() }.getOrElse { store.contacts().map { it.id } }
    }
    var ofPeople by remember { mutableStateOf(rule.forPeople) }
    var query by remember { mutableStateOf("") }
    val q = normalize(query.trim())
    val all = remember(ofPeople, contacts, chats, usersVersion) {
        if (ofPeople) contacts.orEmpty().map(::personEntry).sortedBy { normalize(it.title) }
        else chats.filter { it.kind == ChatKind.Group || (rule.forChannels && it.kind == ChatKind.Channel) }
            .map { chatEntry(it) }.sortedBy { normalize(it.title) }
    }
    val shown = all.filter { q.isEmpty() || normalize("${it.title} ${it.note}").contains(q) }
    val chosen = (if (ofPeople) s.peopleOf(rule) else s.chatsOf(rule)).toSet()
    val shownIds = shown.map { it.id }
    fun set(ids: List<Long>, on: Boolean) = app.settings.update { it.choose(rule, ofPeople, ids, on) }

    ListScreen("Добавить", onClose, action = { SmallButton("Готово", onClick = onClose) }) {
        if (rule.forPeople) Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("Контакты · ${s.peopleOf(rule).size}", ofPeople) { ofPeople = true }
            Chip("Группы и каналы · ${s.chatsOf(rule).size}", !ofPeople) { ofPeople = false }
        }
        SearchField(query, if (ofPeople) "Найти контакт" else "Найти группу") { query = it }
        // For what the list shows now: everything, or the search result.
        Row(Modifier.padding(horizontal = 6.dp)) {
            SmallButton("Выбрать все", enabled = shownIds.any { it !in chosen }) { set(shownIds, true) }
            SmallButton("Снять все", enabled = shownIds.any { it in chosen }) { set(shownIds, false) }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(shown, key = { it.id }) { e ->
                val on = e.id in chosen
                EntryRow(e, Modifier.background(if (on) zen.out else zen.bg).clickable { set(listOf(e.id), !on) }) {
                    Checkbox(on, { set(listOf(e.id), it) }, colors = CheckboxDefaults.colors(checkedColor = zen.accent, checkmarkColor = zen.onAccent))
                }
            }
            if (shown.isEmpty()) item { Note(if (ofPeople && contacts == null) "Загрузка…" else "Ничего не найдено") }
        }
    }
}

/** Sources of forwards hidden in every chat ("Не показывать больше" on a forward adds one). */
@Composable
fun BlockedSourcesScreen(onClose: () -> Unit) {
    val s = LocalSettings.current
    ListScreen("Игнорируемые источники", onClose) {
        LazyColumn(Modifier.fillMaxSize()) {
            item(key = "hint") {
                Note(
                    "Репосты отсюда скрыты во всех чатах: вместо них — «↪ репост (название)». " +
                        "Добавить источник — «Не показывать больше» у репоста.",
                )
            }
            if (s.blockedForwards.isEmpty()) item(key = "empty") { Note("Список пуст") }
            items(s.blockedForwards, key = { "b${it.key}" }) { b ->
                val id = b.key.substringAfter(':').toLongOrNull() ?: b.key.hashCode().toLong()
                val photo = if (b.key.startsWith("user:")) store.user(id)?.profilePhoto?.small else store.chat(id)?.photo
                EntryRow(Entry(id, b.name.ifEmpty { b.key }, "", photo)) {
                    IconText("✕") { app.settings.update { st -> st.copy(blockedForwards = st.blockedForwards.filter { it.key != b.key }) } }
                }
            }
        }
    }
}

/** The rules of one chat as checkable menu items: the same lists as in the settings. */
@Composable
fun ChatRuleItems(chat: ChatSummary) {
    val s = LocalSettings.current
    val person = chat.kind == ChatKind.Private
    val id = if (person) chat.userId else chat.id
    for (rule in rulesFor(chat.kind)) {
        val on = id in (if (person) s.peopleOf(rule) else s.chatsOf(rule))
        val toggle = { app.settings.update { it.choose(rule, person, listOf(id), !on) } }
        DropdownMenuItem(
            text = {
                Text(
                    when (rule) {
                        // Chosen by person, so it also works for their messages in groups.
                        ChatRule.HideMedia -> if (person) "Скрывать медиа этого человека" else "Скрывать медиа"
                        ChatRule.HideForwards -> if (person) "Скрывать репосты этого человека" else "Скрывать репосты"
                        ChatRule.HidePreviews -> if (person) "Скрывать превью YouTube этого человека" else "Скрывать превью YouTube"
                        ChatRule.MuteMedia -> "Приглушать фото"
                        ChatRule.ShowInList -> "Показывать при включённом фильтре"
                    },
                )
            },
            leadingIcon = {
                Checkbox(on, { toggle() }, colors = CheckboxDefaults.colors(checkedColor = zen.accent, checkmarkColor = zen.onAccent))
            },
            onClick = { toggle() },
        )
    }
}

/** "⋮" of an open private chat or group; it stays open, so several things can be set at once. */
@Composable
fun ChatRulesMenu(chat: ChatSummary) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconText("⋮") { open = true }
        DropdownMenu(open, { open = false }, containerColor = zen.bg) { ChatRuleItems(chat) }
    }
}
