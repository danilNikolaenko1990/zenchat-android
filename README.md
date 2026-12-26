# ZenChat for Android

[English](#english) · [Русский](#русский)

<a id="english"></a>

A Telegram client built on the official TDLib library — the mobile version of ZenChat Desktop, with the same
features. The idea: stay in touch with people and never miss a mention in a group, while calmly turning off
pictures, videos and forwards where they get in the way (Zen).

## Features
- First start: enter your own api_id / api_hash (kept only on the phone), then sign in with your number, code and
  cloud password.
- Chat list with search; tabs "All" / "Private" / "Groups" / "Channels" (switch by tapping or swiping); an
  "Only contacts and chosen groups" switch (off by default: every chat is shown); typing indicators, online status,
  read ticks, unread badges, "@" and "♥" markers.
- Channels: notifications per channel, "mark as read", unsubscribe (⋮ menu or long press).
- Chat: close it by swiping right (like Telegram) or with the back gesture; replies and quotes (swipe left, double
  tap or the menu); reactions; forwarding to several chats with a comment; editing (erasing the text offers to
  delete the message); deleting; pinning and the pinned bar; search in the chat; jumps to mentions / reactions /
  the bottom; "@" member suggestions; formatting of selected text; emoji, stickers (packs, favorites,
  recent) and GIFs (saved ones and search via @gif).
- Pictures and files (📎, or pasted from the clipboard and the keyboard): several at once, with a caption and a
  preview before sending. Pictures go as compressed photos in albums, or as files without compression; files go as
  they are, up to 2 GB (4 GB with Premium). Sending shows its progress and can be cancelled; received files are
  downloaded and opened with a tap.
- "Share" in other apps: ZenChat takes text, links, pictures and files and sends them to the chosen chats, groups
  and contacts, with a caption.
- Albums: photos and videos sent together are one message with a grid; swipe through them full screen.
- YouTube links with a preview. When Telegram gives none, the picture and the title are taken from YouTube itself
  (the app then contacts i.ytimg.com and youtube.com). For chosen contacts and chats there is a "Show preview"
  button instead: nothing is loaded until it is tapped. Where videos are hidden, a link stays just a link.
- Storage: how much downloaded media take up, a size limit and how long to keep them (off by default), clearing.
- One long-press menu for everything a message offers, including who read it.
- "Мемасно/репостная" (media digest): a chat's photos, videos, GIFs, links and forwards for the last N hours or
  days, with "seen" marks.
- Zen: hide photos / videos / stickers, YouTube previews and forwards from chosen contacts and in chosen groups; an ignore list of
  forward sources. Set in the settings, or for one chat in its ⋮ menu.
- Look: 16 themes (light / dark follows the system), muted / normal / high-contrast colors, wallpapers, text size,
  muted photos and avatars, still GIFs.
- Notifications while the app is running (there is no background service): private chats and groups separately,
  system sounds to choose from; in groups, by default only mentions and replies to me.

Differences from the desktop app: no hotkeys, tray, autostart or dock badge; window zoom is replaced by text
size; WebM stickers are shown as a still picture.

## Install
Get the APK from Releases (or the artifacts of the latest GitHub Actions run). arm64-v8a only, Android 13+.
On first start you need your own api_id and api_hash: https://my.telegram.org → API development tools.

## Build
1. Build TDLib once: `scripts/build-tdlib.sh` (≈30–60 min; the TDLib commit is pinned in `tdlib.commit`; it puts
   `Client.java`, `TdApi.java` and `libtdjni.so` into the `tdlib` module, they are not in git). Needs cmake, php,
   gperf, JDK 17 and the Android SDK (`ANDROID_HOME`). To update TDLib, change the commit in `tdlib.commit` and run
   the script again.
2. `./gradlew testDebugUnitTest :app:assembleRelease`

No API keys are needed to build: users enter theirs on first start. `TG_API_ID` / `TG_API_HASH` in
`local.properties`, if present, only pre-fill that form (`-PemptyApiForm` turns this off).

Release signing: `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` in
`local.properties` or environment variables. Without them the release is signed with the debug key.

## GitHub Actions
`.github/workflows/build.yml` runs on every push to main and every pull request: it builds TDLib (cached per
commit), runs the tests and builds the APK (an artifact). A `v*` tag also creates a Release with the APK. To sign
with your own key, add the repository secrets `RELEASE_KEYSTORE_BASE64` (the keystore in base64),
`RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`.

---

<a id="русский"></a>

# ZenChat для Android (по-русски)

Клиент Telegram на официальной библиотеке TDLib — мобильная версия ZenChat Desktop с тем же набором функций.
Главная идея: оставаться на связи с людьми и не пропускать упоминания в группах, но спокойно отключать
картинки, видео и репосты там, где они мешают (Zen).

## Что умеет
- Первый запуск: ввод своих api_id / api_hash (хранятся только на телефоне), вход по номеру, коду и облачному
  паролю.
- Список чатов с поиском; вкладки «Все» / «Личные» / «Группы» / «Каналы» (переключаются нажатием и свайпом);
  переключатель «Только контакты и выбранные группы» (по умолчанию выключен, видны все чаты); индикаторы набора
  текста, «в сети», галочки прочтения, значки непрочитанного, «@» и «♥».
- Каналы: уведомления по выбору, «прочитать всё», отписка (меню ⋮ или долгое нажатие).
- Чат: выход свайпом вправо (как в Telegram) или жестом «назад»; ответы и цитаты (свайп влево, двойной тап или
  меню); реакции; пересылка в несколько чатов с комментарием; редактирование (стёртый текст → предложение
  удалить); удаление; закрепление и панель закреплённых; поиск по чату; переход к упоминаниям / реакциям / вниз;
  «@»-подсказки участников; форматирование выделенного текста; эмодзи, стикеры (наборы, избранное, недавние),
  GIF (сохранённые и поиск через @gif).
- Картинки и файлы (📎 или вставкой из буфера обмена и с клавиатуры): сразу несколько, с подписью и предпросмотром.
  Картинки уходят сжатыми фото и альбомами или файлами без сжатия; файлы — как есть, до 2 ГБ (с Premium до 4 ГБ).
  Виден ход отправки, её можно отменить; полученные файлы скачиваются и открываются нажатием.
- «Поделиться» в других приложениях: ZenChat принимает текст, ссылки, картинки и файлы и отправляет их в выбранные
  чаты, группы и контактам, с подписью.
- Альбомы: фото и видео, отправленные вместе, — одно сообщение с сеткой; на весь экран они листаются.
- Ссылки на YouTube с превью. Если Telegram его не даёт, картинка и название берутся с самого YouTube (приложение
  обращается к i.ytimg.com и youtube.com). Для выбранных контактов и чатов вместо превью — кнопка «Показать
  превью»: пока её не нажали, ничего не загружается. Где скрыты видео, ссылка остаётся просто ссылкой.
- Память: сколько занимают скачанные медиа, предельный размер и срок хранения (по умолчанию выключены), очистка.
- Одно меню на долгое нажатие для всего, что можно сделать с сообщением, включая «кто прочитал».
- «Мемасно/репостная»: фото, видео, GIF, ссылки и репосты чата за N часов/дней, отметки «просмотрено».
- Zen: скрытие фото / видео / стикеров, превью YouTube и репостов у выбранных контактов и в группах, игнор-лист источников
  репостов. Настраивается в настройках или для одного чата в его меню ⋮.
- Оформление: 16 тем (светлая/тёмная версия по системе), приглушённые / обычные / контрастные цвета, обои,
  размер текста, приглушение фото и аватарок, неподвижные GIF.
- Уведомления — пока приложение запущено (фонового сервиса нет): личные чаты и группы отдельно, системные звуки
  на выбор; в группах по умолчанию только упоминания и ответы мне.

Отличия от десктопа: нет горячих клавиш, трея, автозапуска и значка в доке; масштаб окна заменён размером текста;
WebM-стикеры показываются неподвижной картинкой.

## Установка
Готовый APK — в разделе Releases (или в артефактах последнего запуска GitHub Actions). Только arm64-v8a, Android 13+.
При первом запуске нужны свои api_id и api_hash: https://my.telegram.org → API development tools.

## Сборка
1. Один раз собрать TDLib: `scripts/build-tdlib.sh` (≈30–60 мин; коммит TDLib зафиксирован в `tdlib.commit`; кладёт
   `Client.java`, `TdApi.java` и `libtdjni.so` в модуль `tdlib`, в git они не попадают). Нужны cmake, php, gperf,
   JDK 17 и Android SDK (`ANDROID_HOME`). Обновить TDLib — поменять коммит в `tdlib.commit` и запустить скрипт снова.
2. `./gradlew testDebugUnitTest :app:assembleRelease`

Ключи API в сборку не нужны: их вводят при первом запуске. `TG_API_ID` / `TG_API_HASH` в `local.properties`, если
есть, только заполняют эту форму заранее (флаг `-PemptyApiForm` это отключает).

Подпись релиза: `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` в
`local.properties` или в переменных окружения. Без них релиз подписывается отладочным ключом.

## GitHub Actions
`.github/workflows/build.yml` на каждый push в main и pull request: собирает TDLib (кэшируется по коммиту), гоняет
тесты и собирает APK (артефакт). Тег `v*` дополнительно создаёт Release с APK. Чтобы подписывать своим ключом,
добавьте секреты репозитория `RELEASE_KEYSTORE_BASE64` (keystore в base64), `RELEASE_STORE_PASSWORD`,
`RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`.
