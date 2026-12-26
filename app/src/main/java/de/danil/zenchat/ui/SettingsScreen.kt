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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import de.danil.zenchat.core.CACHE_LIMITS_MB
import de.danil.zenchat.core.ChatRule
import de.danil.zenchat.core.Contrast
import de.danil.zenchat.core.GroupNotifyMode
import de.danil.zenchat.core.KEEP_MEDIA_DAYS
import de.danil.zenchat.core.Palette
import de.danil.zenchat.core.Settings
import de.danil.zenchat.core.WALLPAPERS
import de.danil.zenchat.core.ZOOM_STEPS
import de.danil.zenchat.core.cacheLimitLabel
import de.danil.zenchat.core.cacheLimitStep
import de.danil.zenchat.core.fileSizeText
import de.danil.zenchat.core.nextZoom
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

private val TABS = listOf("zen" to "Zen", "look" to "Оформление", "chats" to "Чаты", "notify" to "Уведомления", "storage" to "Память", "app" to "Приложение")

/** The tab last opened, kept while the app runs. */
private var lastTab by mutableStateOf("zen")

/** A list opened over the settings. */
private sealed interface Page {
    class Rule(val rule: ChatRule) : Page
    data object Blocked : Page
}

private var page by mutableStateOf<Page?>(null)

private fun update(change: (Settings) -> Settings) = app.settings.update(change)

@Composable
fun SettingsScreen(onClose: () -> Unit) {
    DisposableEffect(Unit) { onDispose { page = null } }
    // People's names for the summaries: TDLib sends every contact's data along with the answer.
    LaunchedEffect(Unit) { runCatching { store.send(TdApi.GetContacts()) } }
    // Kept here, so coming back from a list finds the settings where they were.
    val scroll = rememberScrollState()
    when (val p = page) {
        is Page.Rule -> return RuleScreen(p.rule) { page = null }
        Page.Blocked -> return BlockedSourcesScreen { page = null }
        null -> Unit
    }
    Column(Modifier.fillMaxSize().background(zen.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconText("←", onClick = onClose)
            Text("Настройки", color = zen.text, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((t, label) in TABS) Chip(label, t == lastTab) { lastTab = t }
        }
        HorizontalDivider(color = zen.line)
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp)) {
            when (lastTab) {
                "look" -> LookTab()
                "chats" -> ChatsTab()
                "notify" -> NotifyTab()
                "storage" -> StorageTab()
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
fun CheckRow(checked: Boolean, label: String, hint: String? = null, onChange: (Boolean) -> Unit) {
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
        "По умолчанию всё видно, как в обычной Телеге. Выберите контакты и группы, где нужно спокойствие: там фото и видео " +
            "заменяются подписью вроде «[фото]», а репосты — строкой «↪ репост».",
    )
    Spacer(Modifier.height(8.dp))
    if (confirmReset) {
        Text("Очистить все списки ниже? Фото, видео, превью и репосты станут видны везде.", color = zen.text)
        Row {
            SmallButton("Очистить", danger = true) {
                update { it.copy(hideMediaFromUserIds = emptyList(), hideMediaInChatIds = emptyList(), hideForwardsFromUserIds = emptyList(), hideForwardsInChatIds = emptyList(), hidePreviewsFromUserIds = emptyList(), hidePreviewsInChatIds = emptyList(), blockedForwards = emptyList()) }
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
    Hint(if (plain) "Сейчас ничего не скрыто" else "Очищает все списки ниже: фото, видео, стикеры, превью и репосты видны везде")

    H3("Скрывать медиа")
    Hint("Что скрывать у выбранных контактов и в выбранных чатах:")
    CheckRow(s.zenHidePhotos, "Скрывать фото") { v -> update { it.copy(zenHidePhotos = v) } }
    CheckRow(s.zenHideVideos, "Скрывать видео") { v -> update { it.copy(zenHideVideos = v) } }
    CheckRow(s.zenHideStickers, "Скрывать стикеры и GIF") { v -> update { it.copy(zenHideStickers = v) } }
    RuleRow(ChatRule.HideMedia, "У кого скрывать") { page = Page.Rule(ChatRule.HideMedia) }

    H3("Скрывать превью YouTube")
    Hint("Вместо картинки и названия видео — кнопка «Показать превью»")
    RuleRow(ChatRule.HidePreviews, "У кого скрывать") { page = Page.Rule(ChatRule.HidePreviews) }

    H3("Скрывать репосты")
    RuleRow(ChatRule.HideForwards, "У кого скрывать") { page = Page.Rule(ChatRule.HideForwards) }
    NavRow("Игнорируемые источники", if (s.blockedForwards.isEmpty()) "список пуст" else "${s.blockedForwards.size}, скрыты во всех чатах") { page = Page.Blocked }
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
    H3("Приглушение фото")
    Hint(
        if (s.contrast == Contrast.Soft) "Сейчас включены приглушённые цвета: фото приглушены везде, при просмотре можно показать их в цвете."
        else "Фото приглушаются вместе с приложением — когда выбраны приглушённые цвета (кнопка ◐). Сейчас они в полном цвете.",
    )
    RuleRow(ChatRule.MuteMedia, "Всегда приглушать в группах") { page = Page.Rule(ChatRule.MuteMedia) }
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
    if (s.filterChats) RuleRow(ChatRule.ShowInList, "Какие группы показывать") { page = Page.Rule(ChatRule.ShowInList) }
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

/** Like Telegram's "Использование памяти": what downloads take up, the size limit, how long they stay, clearing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageTab() {
    val s = LocalSettings.current
    val usage by app.storage.usage.collectAsStateWithLifecycle()
    val clearing by app.storage.clearing.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { app.storage.refresh() }

    H3("Сейчас на телефоне")
    val u = usage
    if (u == null) Text("Считаю…", color = zen.muted)
    else {
        Text("Фото, видео и файлы: ${fileSizeText(u.media).ifEmpty { "пусто" }}", color = zen.text)
        Text("Аватарки, стикеры и миниатюры: ${fileSizeText(u.service).ifEmpty { "пусто" }}", color = zen.text)
    }
    if (confirm) {
        Text("Удалить с телефона всё скачанное? В Telegram всё останется и загрузится снова, когда понадобится.", color = zen.text, modifier = Modifier.padding(top = 6.dp))
        Row {
            SmallButton("Удалить", danger = true) { confirm = false; app.storage.clearAll() }
            SmallButton("Отмена") { confirm = false }
        }
    } else SmallButton(if (clearing) "Очищаю…" else "Очистить кеш", danger = true, enabled = !clearing && (u == null || u.total > 0)) { confirm = true }

    // The slider moves freely; the limit changes (and old files go) only when it is let go.
    var step by remember(s.cacheLimitMb) { mutableFloatStateOf(cacheLimitStep(s.cacheLimitMb).toFloat()) }
    H3("Предельный размер: ${cacheLimitLabel(CACHE_LIMITS_MB[step.roundToInt()])}")
    Slider(
        step, { step = it },
        onValueChangeFinished = { val mb = CACHE_LIMITS_MB[step.roundToInt()]; update { it.copy(cacheLimitMb = mb) } },
        valueRange = 0f..CACHE_LIMITS_MB.lastIndex.toFloat(), steps = CACHE_LIMITS_MB.size - 2,
        colors = SliderDefaults.colors(thumbColor = zen.accent, activeTrackColor = zen.accent, inactiveTrackColor = zen.line),
    )
    Hint("Когда фото, видео и файлы занимают больше, самые старые удаляются с телефона.")

    H3("Хранить медиа")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((days, label) in KEEP_MEDIA_DAYS) Chip(label, s.keepMediaDays == days) { update { it.copy(keepMediaDays = days) } }
    }
    Hint("Скачанное раньше этого срока удаляется. Аватарки, стикеры и миниатюры остаются. Из Telegram ничего не удаляется: нужное загрузится снова.")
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
