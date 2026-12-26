package de.danil.zenchat.core

import org.json.JSONArray
import org.json.JSONObject

enum class GroupNotifyMode { All, Mentions, Off }

/** Softer or sharper colors on top of the theme. */
enum class Contrast { Soft, Normal, High }

enum class DigestUnit { Hours, Days }

enum class SeenFilter { Unseen, Seen, All }

/** A source of forwards the user chose never to see again (in every chat). */
data class BlockedSource(
    /** "chat:<id>" for channels and chats, "user:<id>" for people, "name:<name>" for hidden authors. */
    val key: String,
    /** Its name when it was blocked, for the settings list (the chat may not be loaded later). */
    val name: String,
)

/** Same settings as ZenChat Desktop (settings.ts); "zoom" scales the text here. */
data class Settings(
    /**
     * Zen: everything is shown, like in Telegram, except what is chosen here. Photos / videos / GIFs from these
     * people (and mine in the private chat with them) are replaced by labels like "[фото]".
     */
    val hideMediaFromUserIds: List<Long> = emptyList(),
    /** The same in these groups, for everyone's messages. */
    val hideMediaInChatIds: List<Long> = emptyList(),
    /** What is hidden from the contacts and in the groups above: photos, videos, stickers with GIFs. */
    val zenHidePhotos: Boolean = true,
    val zenHideVideos: Boolean = true,
    val zenHideStickers: Boolean = true,
    /** Forwards from these people become "↪ репост". */
    val hideForwardsFromUserIds: List<Long> = emptyList(),
    /** The same in these groups, for everyone's forwards. */
    val hideForwardsInChatIds: List<Long> = emptyList(),
    /** YouTube previews from these people become a "Показать превью" button; nothing is loaded until it's tapped. */
    val hidePreviewsFromUserIds: List<Long> = emptyList(),
    /** The same in these groups, for everyone's messages. */
    val hidePreviewsInChatIds: List<Long> = emptyList(),
    /** Channels / people whose forwards are always hidden, in every chat ("don't show again"). */
    val blockedForwards: List<BlockedSource> = emptyList(),
    /** Photos in these groups are always muted (grayish); elsewhere only in the muted color mode. */
    val muteMediaInChatIds: List<Long> = emptyList(),
    /** Avatars in full color instead of muted. */
    val brightAvatars: Boolean = false,
    /** GIFs and stickers stay still and play only when tapped. */
    val gifStill: Boolean = false,
    val notifyPrivate: Boolean = true,
    val groupNotifyMode: GroupNotifyMode = GroupNotifyMode.Mentions,
    /** Notification sound URI; "" = silent, "auto" = pick a system sound on first start. */
    val privateSound: String = "auto",
    val groupSound: String = "auto",
    /** Show (and notify about) only contacts and the groups in [visibleGroupIds]. */
    val filterChats: Boolean = false,
    val visibleGroupIds: List<Long> = emptyList(),
    /** Channels live under their own "Каналы" tab (never in the main list); off: no channels anywhere, nor the tab. */
    val showChannels: Boolean = true,
    /** Channels whose new posts ring (chosen one by one in a channel's menu; others stay silent). */
    val notifyChannelIds: List<Long> = emptyList(),
    /** Color theme id from Themes; its light or dark variant follows the system. */
    val theme: String = "zen",
    val contrast: Contrast = Contrast.Normal,
    /** Chat wallpaper: "theme" (the theme's own), "none" or an id from Wallpapers. */
    val wallpaper: String = "theme",
    /** Text scale, 1 = 100%. */
    val zoom: Float = 1f,
    /** The last period of the "media for a period" screen. */
    val digestAmount: Int = 24,
    val digestUnit: DigestUnit = DigestUnit.Hours,
    /** Its last "seen" filter. */
    val digestSeenFilter: SeenFilter = SeenFilter.All,
    /** Photos and avatars in full color on that screen (elsewhere they stay muted). */
    val digestColor: Boolean = false,
    /** Downloaded photos, videos and files take up at most this many MB, the oldest are deleted; 0 = no limit. */
    val cacheLimitMb: Int = 0,
    /** Downloaded media older than this many days are deleted; 0 = kept always. */
    val keepMediaDays: Int = 0,
) {
    fun toJson(): String = JSONObject().apply {
        put("version", VERSION)
        put("hideMediaFromUserIds", ids(hideMediaFromUserIds))
        put("hideMediaInChatIds", ids(hideMediaInChatIds))
        put("zenHidePhotos", zenHidePhotos)
        put("zenHideVideos", zenHideVideos)
        put("zenHideStickers", zenHideStickers)
        put("hideForwardsFromUserIds", ids(hideForwardsFromUserIds))
        put("hideForwardsInChatIds", ids(hideForwardsInChatIds))
        put("hidePreviewsFromUserIds", ids(hidePreviewsFromUserIds))
        put("hidePreviewsInChatIds", ids(hidePreviewsInChatIds))
        put("blockedForwards", JSONArray().apply {
            blockedForwards.forEach { put(JSONObject().put("key", it.key).put("name", it.name)) }
        })
        put("muteMediaInChatIds", ids(muteMediaInChatIds))
        put("brightAvatars", brightAvatars)
        put("gifStill", gifStill)
        put("notifyPrivate", notifyPrivate)
        put("groupNotifyMode", groupNotifyMode.name)
        put("privateSound", privateSound)
        put("groupSound", groupSound)
        put("filterChats", filterChats)
        put("visibleGroupIds", ids(visibleGroupIds))
        put("showChannels", showChannels)
        put("notifyChannelIds", ids(notifyChannelIds))
        put("theme", theme)
        put("contrast", contrast.name)
        put("wallpaper", wallpaper)
        put("zoom", zoom.toDouble())
        put("digestAmount", digestAmount)
        put("digestUnit", digestUnit.name)
        put("digestSeenFilter", digestSeenFilter.name)
        put("digestColor", digestColor)
        put("cacheLimitMb", cacheLimitMb)
        put("keepMediaDays", keepMediaDays)
    }.toString()

    companion object {
        private fun ids(list: List<Long>) = JSONArray().apply { list.forEach { put(it) } }

        /** Unknown or broken values fall back to the defaults, field by field. */
        /** Format of the saved settings: 2 = the chat filter is off by default. */
        const val VERSION = 2

        fun fromJson(json: String?): Settings {
            val d = Settings()
            if (json.isNullOrBlank()) return d
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return d
            fun ids(name: String, def: List<Long>): List<Long> {
                val a = o.optJSONArray(name) ?: return def
                return (0 until a.length()).mapNotNull { a.optLong(it).takeIf { v -> v != 0L } }
            }
            fun bool(name: String, def: Boolean) = if (o.has(name)) o.optBoolean(name, def) else def
            fun str(name: String, def: String) = if (o.has(name)) o.optString(name, def) else def
            fun <E : Enum<E>> enum(name: String, values: Array<E>, def: E) =
                values.firstOrNull { it.name == o.optString(name) } ?: def
            val blocked = o.optJSONArray("blockedForwards")?.let { a ->
                (0 until a.length()).mapNotNull { i ->
                    val b = a.optJSONObject(i) ?: return@mapNotNull null
                    val key = b.optString("key")
                    if (key.isBlank()) null else BlockedSource(key, b.optString("name"))
                }
            } ?: d.blockedForwards
            return Settings(
                hideMediaFromUserIds = ids("hideMediaFromUserIds", d.hideMediaFromUserIds),
                hideMediaInChatIds = ids("hideMediaInChatIds", d.hideMediaInChatIds),
                zenHidePhotos = bool("zenHidePhotos", d.zenHidePhotos),
                zenHideVideos = bool("zenHideVideos", d.zenHideVideos),
                zenHideStickers = bool("zenHideStickers", d.zenHideStickers),
                hideForwardsFromUserIds = ids("hideForwardsFromUserIds", d.hideForwardsFromUserIds),
                hideForwardsInChatIds = ids("hideForwardsInChatIds", d.hideForwardsInChatIds),
                hidePreviewsFromUserIds = ids("hidePreviewsFromUserIds", d.hidePreviewsFromUserIds),
                hidePreviewsInChatIds = ids("hidePreviewsInChatIds", d.hidePreviewsInChatIds),
                blockedForwards = blocked,
                muteMediaInChatIds = ids("muteMediaInChatIds", d.muteMediaInChatIds),
                brightAvatars = bool("brightAvatars", d.brightAvatars),
                gifStill = bool("gifStill", d.gifStill),
                notifyPrivate = bool("notifyPrivate", d.notifyPrivate),
                groupNotifyMode = enum("groupNotifyMode", GroupNotifyMode.entries.toTypedArray(), d.groupNotifyMode),
                privateSound = str("privateSound", d.privateSound),
                groupSound = str("groupSound", d.groupSound),
                // Saved before version 2 the chat filter was on by default: it's turned off once, so every chat,
                // group and contact shows (turned on again later, it stays on).
                filterChats = if (o.optInt("version", 1) < 2) d.filterChats else bool("filterChats", d.filterChats),
                visibleGroupIds = ids("visibleGroupIds", d.visibleGroupIds),
                showChannels = bool("showChannels", d.showChannels),
                notifyChannelIds = ids("notifyChannelIds", d.notifyChannelIds),
                theme = str("theme", d.theme),
                contrast = enum("contrast", Contrast.entries.toTypedArray(), d.contrast),
                wallpaper = str("wallpaper", d.wallpaper),
                zoom = if (o.has("zoom")) o.optDouble("zoom", 1.0).toFloat() else d.zoom,
                digestAmount = if (o.has("digestAmount")) o.optInt("digestAmount", d.digestAmount) else d.digestAmount,
                digestUnit = enum("digestUnit", DigestUnit.entries.toTypedArray(), d.digestUnit),
                digestSeenFilter = enum("digestSeenFilter", SeenFilter.entries.toTypedArray(), d.digestSeenFilter),
                digestColor = bool("digestColor", d.digestColor),
                cacheLimitMb = o.optInt("cacheLimitMb", d.cacheLimitMb).coerceAtLeast(0),
                keepMediaDays = o.optInt("keepMediaDays", d.keepMediaDays).coerceAtLeast(0),
            )
        }
    }
}

/** Text scale steps (the desktop's zoom steps). */
val ZOOM_STEPS = listOf(0.8f, 0.9f, 1f, 1.1f, 1.25f, 1.5f)

/** The next step up (+1) or down (-1) from [current], which may lie between steps. */
fun nextZoom(current: Float, direction: Int): Float =
    if (direction > 0) ZOOM_STEPS.firstOrNull { it > current + 0.001f } ?: ZOOM_STEPS.last()
    else ZOOM_STEPS.lastOrNull { it < current - 0.001f } ?: ZOOM_STEPS.first()
