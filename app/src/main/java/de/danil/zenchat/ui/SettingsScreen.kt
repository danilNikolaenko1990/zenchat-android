package de.danil.zenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.danil.zenchat.BuildConfig
import de.danil.zenchat.core.ChatKind
import de.danil.zenchat.core.Contrast
import de.danil.zenchat.core.GroupNotifyMode
import de.danil.zenchat.core.Palette
import de.danil.zenchat.core.Settings
import de.danil.zenchat.core.WALLPAPERS
import de.danil.zenchat.core.ZOOM_STEPS
import de.danil.zenchat.core.nextZoom
import de.danil.zenchat.core.normalize
import de.danil.zenchat.core.nothingHidden
import de.danil.zenchat.core.themeById
import de.danil.zenchat.core.themesByLightness
import de.danil.zenchat.core.wallpaperSpec
import de.danil.zenchat.notify.Sound
import org.drinkless.tdlib.TdApi
import kotlin.math.roundToInt

private val GROUP_MODES = listOf(
    GroupNotifyMode.Mentions to "Только упоминания и ответы мне",
    GroupNotifyMode.All to "Все сообщения (кроме заглушённых групп)",
    GroupNotifyMode.Off to "Не уведомлять",
)

private val TABS = listOf("zen" to "Zen", "look" to "Оформление", "chats" to "Чаты", "notify" to "Уведомления", "app" to "Приложение")

/** The tab last opened, kept while the app runs. */
private var lastTab by mutableStateOf("zen")

private fun update(change: (Settings) -> Settings) = app.settings.update(change)

@Composable
fun SettingsScreen(onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().background(zen.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconText("←", onClick = onClose)
            Text("Настройки", color = zen.text, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((t, label) in TABS) Chip(label, t == lastTab) { lastTab = t }
        }
        HorizontalDivider(color = zen.line)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            when (lastTab) {
                "look" -> LookTab()
                "chats" -> ChatsTab()
                "notify" -> NotifyTab()
                "app" -> AppTab()
                else -> ZenTab()
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun H3(text: String) = Text(text, color = zen.text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))

@Composable
private fun Hint(text: String) = Text(text, color = zen.muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 2.dp))

@Composable
private fun CheckRow(checked: Boolean, label: String, hint: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange, colors = CheckboxDefaults.colors(checkedColor = zen.accent, checkmarkColor = zen.onAccent))
        Column(Modifier.weight(1f)) {
            Text(label, color = zen.text)
            hint?.let { Hint(it) }
        }
    }
}

@Composable
private fun RadioRow(selected: Boolean, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick, colors = RadioButtonDefaults.colors(selectedColor = zen.accent))
        Text(label, color = zen.text)
    }
}

@Composable
private fun ZenTab() {
    val s = LocalSettings.current
    var confirmReset by remember { mutableStateOf(false) }
    val plain = nothingHidden(s)
    Hint(
        "По умолчанию всё видно, как в обычной Телеге. Отметьте контакты и группы, где нужно спокойствие: там фото и видео " +
            "заменяются подписью вроде «[фото]», а репосты — строкой «↪ репост».",
    )
    Spacer(Modifier.height(8.dp))
    if (confirmReset) {
        Text("Снять все галочки ниже? Фото, видео и репосты станут видны везде.", color = zen.text)
        Row {
            SmallButton("Снять", danger = true) {
                update { it.copy(hideMediaFromUserIds = emptyList(), hideMediaInChatIds = emptyList(), hideForwardsFromUserIds = emptyList(), hideForwardsInChatIds = emptyList(), blockedForwards = emptyList()) }
                confirmReset = false
            }
            SmallButton("Отмена") { confirmReset = false }
        }
    } else {
        Text(
            "Поведение как в обычной Телеге",
            color = if (plain) zen.muted else zen.onAccent, fontWeight = FontWeight.Medium,
            modifier = Modifier.fillMaxWidth().chip(if (plain) zen.inBubble else zen.error, 10.dp)
                .clickable(enabled = !plain) { confirmReset = true }.padding(14.dp),
        )
    }
    Hint(if (plain) "Сейчас ничего не скрыто" else "Снимает все галочки ниже и очищает игнор-лист: фото, видео, стикеры и репосты видны везде")

    H3("Скрывать медиа")
    Hint("Что скрывать у выбранных ниже контактов и в выбранных группах:")
    CheckRow(s.zenHidePhotos, "Скрывать фото") { v -> update { it.copy(zenHidePhotos = v) } }
    CheckRow(s.zenHideVideos, "Скрывать видео") { v -> update { it.copy(zenHideVideos = v) } }
    CheckRow(s.zenHideStickers, "Скрывать стикеры и GIF") { v -> update { it.copy(zenHideStickers = v) } }
    HideLists(s.hideMediaFromUserIds, s.hideMediaInChatIds, { ids -> update { it.copy(hideMediaFromUserIds = ids) } }, { ids -> update { it.copy(hideMediaInChatIds = ids) } })

    H3("Скрывать репосты")
    Hint("Своя пара списков, не связанная с фото и видео")
    HideLists(s.hideForwardsFromUserIds, s.hideForwardsInChatIds, { ids -> update { it.copy(hideForwardsFromUserIds = ids) } }, { ids -> update { it.copy(hideForwardsInChatIds = ids) } })

    H3("Игнорируемые источники репостов")
    Hint(
        "Репосты отсюда скрыты во всех чатах, даже там, где репосты показываются: вместо них — «↪ репост (название)». " +
            "Добавить источник — «Не показывать больше» у репоста.",
    )
    if (s.blockedForwards.isEmpty()) Hint("Список пуст")
    for (b in s.blockedForwards) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(b.name.ifEmpty { b.key }, color = zen.text, modifier = Modifier.weight(1f))
            SmallButton("Удалить") { update { st -> st.copy(blockedForwards = st.blockedForwards.filter { it.key != b.key }) } }
        }
    }
}

/** Contacts and groups where something is hidden: one list at a time, switched like tabs. */
@Composable
private fun HideLists(userIds: List<Long>, chatIds: List<Long>, setUsers: (List<Long>) -> Unit, setChats: (List<Long>) -> Unit) {
    var which by remember { mutableStateOf("contacts") }
    Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("Контакты · ${userIds.size}", which == "contacts") { which = "contacts" }
        Chip("Группы · ${chatIds.size}", which == "groups") { which = "groups" }
    }
    if (which == "contacts") ContactPicker(userIds, setUsers) else GroupPicker(chatIds, setChats, includeChannels = true)
}

/** "Select all" / "Clear all" over the items a list shows now (the search result, if any). */
@Composable
private fun BulkButtons(shown: List<Long>, selected: List<Long>, onChange: (List<Long>) -> Unit) {
    val allOn = shown.isNotEmpty() && shown.all { it in selected }
    val noneOn = shown.none { it in selected }
    Row {
        SmallButton("Выбрать все", enabled = !allOn) { onChange((selected + shown).distinct()) }
        SmallButton("Снять все", enabled = !noneOn) { onChange(selected.filter { it !in shown }) }
    }
}

/** A checkbox list with the chosen items on top, on a tinted background, set apart from the rest. */
@Composable
private fun PickList(items: List<Pair<Long, String>>, chosen: Set<Long>, onToggle: (Long, Boolean) -> Unit) {
    val on = items.filter { it.first in chosen }
    val off = items.filter { it.first !in chosen }
    Column(Modifier.fillMaxWidth().border(1.dp, zen.line, RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp))) {
        if (on.isNotEmpty()) Hint("   Выбрано")
        for ((id, label) in on) PickRow(label, true, zen.out) { onToggle(id, false) }
        if (on.isNotEmpty() && off.isNotEmpty()) Hint("   Остальные")
        // A long list is cut to keep the screen light; the search finds the rest.
        for ((id, label) in off.take(150)) PickRow(label, false, zen.bg) { onToggle(id, true) }
        if (off.size > 150) Hint("   …и ещё ${off.size - 150}: найдите через поиск")
    }
}

@Composable
private fun PickRow(label: String, checked: Boolean, bg: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(bg).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, { onClick() }, colors = CheckboxDefaults.colors(checkedColor = zen.accent, checkmarkColor = zen.onAccent))
        Text(label, color = zen.text)
    }
}

/** Groups (and channels where they count): those that stay visible with the filter on, or where zen hides things. */
@Composable
private fun GroupPicker(selected: List<Long>, onChange: (List<Long>) -> Unit, includeChannels: Boolean) {
    val chats by store.chats.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    val groups = chats
        .filter { it.kind != ChatKind.Private && (includeChannels || it.kind != ChatKind.Channel) }
        .filter { normalize(it.title).contains(normalize(query.trim())) }
        .sortedBy { normalize(it.title) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Выбрано групп: ${selected.size}", color = zen.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        BulkButtons(groups.map { it.id }, selected, onChange)
    }
    SearchField(query, "Найти группу") { query = it }
    PickList(
        groups.map { it.id to it.title + if (it.kind == ChatKind.Channel) " · канал" else "" },
        selected.toSet(),
    ) { id, on -> onChange(if (on) selected + id else selected - id) }
    if (groups.isEmpty()) Hint("Ничего не найдено")
}

@Composable
private fun ContactPicker(selected: List<Long>, onChange: (List<Long>) -> Unit) {
    // The full contact list; TDLib sends every user's data before answering, so names are known by then.
    var ids by remember { mutableStateOf<List<Long>?>(null) }
    LaunchedEffect(Unit) {
        ids = runCatching { store.send(TdApi.GetContacts()).userIds.toList() }.getOrElse { store.contacts().map { it.id } }
    }
    var query by remember { mutableStateOf("") }
    val q = normalize(query.trim())
    val people = ((ids ?: emptyList()) + selected).distinct()
        .map { Triple(it, store.userName(it), store.username(it)) }
        .filter { q.isEmpty() || normalize("${it.second} ${it.third.orEmpty()}").contains(q) }
        .sortedBy { normalize(it.second) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Выбрано контактов: ${selected.size}", color = zen.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        BulkButtons(people.map { it.first }, selected, onChange)
    }
    SearchField(query, "Найти контакт") { query = it }
    PickList(people.map { (id, name, username) -> id to (name + (username?.let { " · @$it" } ?: "")) }, selected.toSet()) { id, on ->
        onChange(if (on) selected + id else selected - id)
    }
    if (ids == null) Hint("Загрузка…")
    else if (people.isEmpty()) Hint("Ничего не найдено")
}

private val CONTRASTS = listOf(Contrast.Soft to "приглушённые", Contrast.Normal to "обычные", Contrast.High to "контрастные")

@Composable
private fun LookTab() {
    val s = LocalSettings.current
    H3("Тема")
    ThemePicker(s.theme)
    Text("Цвета:", color = zen.text, modifier = Modifier.padding(top = 10.dp))
    for ((c, label) in CONTRASTS) RadioRow(s.contrast == c, label) { update { it.copy(contrast = c) } }
    Hint("Быстро переключить — кнопка ◐ рядом с поиском. Действует и на аватарки.")

    H3("Размер текста")
    Row(verticalAlignment = Alignment.CenterVertically) {
        SmallButton("−", enabled = s.zoom > ZOOM_STEPS.first()) { update { it.copy(zoom = nextZoom(it.zoom, -1)) } }
        Text("${(s.zoom * 100).roundToInt()}%", color = zen.text, modifier = Modifier.padding(horizontal = 8.dp))
        SmallButton("+", enabled = s.zoom < ZOOM_STEPS.last()) { update { it.copy(zoom = nextZoom(it.zoom, 1)) } }
        SmallButton("100%", enabled = s.zoom != 1f) { update { it.copy(zoom = 1f) } }
    }

    H3("Фон чата")
    WallpaperPicker(s.wallpaper, s.theme)

    MuteMedia()

    H3("Аватарки и анимация")
    CheckRow(s.brightAvatars, "Не приглушать цвет аватарок") { v -> update { it.copy(brightAvatars = v) } }
    CheckRow(s.gifStill, "Не воспроизводить анимацию GIF и стикеров", "Показывается неподвижная картинка, анимация — по нажатию") { v ->
        update { it.copy(gifStill = v) }
    }
}

/** Muted photos: follow the muted color mode, plus groups where they are always muted. */
@Composable
private fun MuteMedia() {
    val s = LocalSettings.current
    var open by remember { mutableStateOf(false) }
    val on = open || s.muteMediaInChatIds.isNotEmpty()
    H3("Приглушение фото")
    Hint(
        if (s.contrast == Contrast.Soft) "Сейчас включены приглушённые цвета: фото приглушены везде, при просмотре можно показать их в цвете."
        else "Фото приглушаются вместе с приложением — когда выбраны приглушённые цвета (кнопка ◐). Сейчас они в полном цвете.",
    )
    CheckRow(on, "Приглушать фото в выбранных группах", "В этих группах фото приглушены всегда, при любых цветах") { v ->
        open = v
        if (!v) update { it.copy(muteMediaInChatIds = emptyList()) }
    }
    if (on) GroupPicker(s.muteMediaInChatIds, { ids -> update { it.copy(muteMediaInChatIds = ids) } }, includeChannels = true)
}

/** Theme cards from the lightest to the darkest; a tap applies the theme at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemePicker(selected: String) {
    val dark = zen.dark
    Hint(
        "У каждой темы светлая и тёмная версия: они меняются вместе с дневным и ночным режимом системы. Сейчас — " +
            if (dark) "ночной, показаны тёмные версии." else "дневной, показаны светлые версии.",
    )
    FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (t in themesByLightness(dark)) {
            val pal = if (dark) t.dark else t.light
            Column(
                Modifier.width(104.dp).clip(RoundedCornerShape(10.dp))
                    .border(if (t.id == selected) 2.dp else 1.dp, if (t.id == selected) zen.accent else zen.line, RoundedCornerShape(10.dp))
                    .clickable { update { it.copy(theme = t.id) } }.padding(6.dp),
            ) {
                ThemePreview(pal)
                Text(t.name, color = zen.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                Text(t.source, color = zen.muted, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ThemePreview(pal: Palette) {
    Row(Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(6.dp)).background(hex(pal.bg))) {
        Column(Modifier.width(30.dp).fillMaxHeight().background(hex(pal.side)).padding(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.fillMaxWidth(0.9f).height(5.dp).background(hex(pal.out)))
            Box(Modifier.fillMaxWidth(0.7f).height(5.dp).background(hex(pal.muted).copy(alpha = 0.5f)))
            Box(Modifier.fillMaxWidth(0.8f).height(5.dp).background(hex(pal.muted).copy(alpha = 0.5f)))
        }
        Column(Modifier.weight(1f).fillMaxHeight().wallpaper(pal.wallpaper, hex(pal.bg)).padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.fillMaxWidth(0.6f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(hex(pal.inBubble)))
            Box(Modifier.fillMaxWidth().padding(start = 16.dp)) { Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(3.dp)).background(hex(pal.out))) }
            Box(Modifier.fillMaxWidth(0.3f).height(4.dp).background(hex(pal.accent)))
        }
    }
}

/** Wallpaper tiles in the current light / dark version; a tap applies it at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WallpaperPicker(selected: String, theme: String) {
    val dark = zen.dark
    val pal = themeById(theme).let { if (dark) it.dark else it.light }
    val tiles = listOf(
        Triple("theme", "Как в теме", pal.wallpaper),
        Triple("none", "Без фона", null),
    ) + WALLPAPERS.map { Triple(it.id, it.name, wallpaperSpec(it.id, dark)) }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((id, name, spec) in tiles) {
            Column(
                Modifier.width(76.dp).clickable { update { it.copy(wallpaper = id) } },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.size(72.dp, 96.dp).clip(RoundedCornerShape(8.dp))
                        .border(if (id == selected) 2.dp else 1.dp, if (id == selected) zen.accent else zen.line, RoundedCornerShape(8.dp))
                        .wallpaper(spec, hex(pal.bg)).padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom),
                ) {
                    Box(Modifier.size(36.dp, 10.dp).clip(RoundedCornerShape(4.dp)).background(hex(pal.inBubble)))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        Box(Modifier.size(32.dp, 10.dp).clip(RoundedCornerShape(4.dp)).background(hex(pal.out)))
                    }
                }
                Text(name, color = zen.text, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ChatsTab() {
    val s = LocalSettings.current
    CheckRow(s.filterChats, "Показывать только контакты и выбранные группы", "Остальные чаты скрыты и не присылают уведомлений. По умолчанию выключено — видны все чаты. Быстро переключить — переключатель над списком чатов") { v ->
        update { it.copy(filterChats = v) }
    }
    // Channels never show in the main list (they have their own tab), so the chat filter lists groups only.
    if (s.filterChats) GroupPicker(s.visibleGroupIds, { ids -> update { it.copy(visibleGroupIds = ids) } }, includeChannels = false)
    H3("Каналы")
    CheckRow(
        s.showChannels, "Показывать каналы",
        "Каналы — на отдельной вкладке «Каналы» над списком чатов, там же в меню ⋮ уведомления и отписка. Выключите — каналов не будет нигде, и уведомлений от них тоже",
    ) { v -> update { it.copy(showChannels = v) } }
}

@Composable
private fun NotifyTab() {
    val s = LocalSettings.current
    val sounds = remember { app.notifier.sounds() }
    Hint("Уведомления приходят, пока приложение запущено.")
    H3("Личные чаты")
    CheckRow(s.notifyPrivate, "Уведомлять о сообщениях") { v -> update { it.copy(notifyPrivate = v) } }
    SoundPicker(sounds, s.privateSound) { v -> update { it.copy(privateSound = v) } }
    H3("Группы")
    for ((mode, label) in GROUP_MODES) RadioRow(s.groupNotifyMode == mode, label) { update { it.copy(groupNotifyMode = mode) } }
    SoundPicker(sounds, s.groupSound) { v -> update { it.copy(groupSound = v) } }
}

@Composable
private fun SoundPicker(sounds: List<Sound>, value: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val title = if (value.isEmpty()) "Без звука" else sounds.firstOrNull { it.uri == value }?.title ?: "Системный"
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Звук: ", color = zen.text)
        Box {
            Text(
                "$title ▾", color = zen.accent,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { open = true }.padding(horizontal = 8.dp, vertical = 8.dp),
            )
            DropdownMenu(open, { open = false }, containerColor = zen.bg) {
                DropdownMenuItem(text = { Text("Без звука") }, onClick = { onChange(""); open = false })
                for (snd in sounds) DropdownMenuItem(
                    text = { Text(snd.title) },
                    onClick = {
                        onChange(snd.uri)
                        app.notifier.play(snd.uri)
                        open = false
                    },
                )
            }
        }
        SmallButton("▶ Прослушать", enabled = value.isNotEmpty()) { app.notifier.play(value) }
    }
}

@Composable
private fun AppTab() {
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmKeys by remember { mutableStateOf(false) }
    H3("Аккаунт")
    if (confirmLogout) {
        Text("Выйти из аккаунта на этом телефоне?", color = zen.text)
        Row {
            SmallButton("Выйти", danger = true) { store.logOut() }
            SmallButton("Отмена") { confirmLogout = false }
        }
    } else SmallButton("Выйти из аккаунта", danger = true) { confirmLogout = true }
    H3("Ключи API")
    Hint("api_id и api_hash хранятся только на этом телефоне.")
    if (confirmKeys) {
        Text("Ввести api_id и api_hash заново? Приложение перезапустится.", color = zen.text)
        Row {
            SmallButton("Ввести заново", danger = true) { app.resetCredentials() }
            SmallButton("Отмена") { confirmKeys = false }
        }
    } else SmallButton("Ввести ключи API заново") { confirmKeys = true }
    Spacer(Modifier.height(16.dp))
    Hint("Версия ${BuildConfig.VERSION_NAME}")
}
