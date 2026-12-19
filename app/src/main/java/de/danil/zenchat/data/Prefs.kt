package de.danil.zenchat.data

import android.content.Context
import de.danil.zenchat.core.Settings
import de.danil.zenchat.core.trimmed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray

/** The app's settings, kept as JSON (the same fields as the desktop app's localStorage). */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(Settings.fromJson(prefs.getString("settings", null)))
    val state: StateFlow<Settings> = _state
    val value get() = _state.value

    fun update(change: (Settings) -> Settings) {
        synchronized(this) {
            val next = change(_state.value)
            _state.value = next
            prefs.edit().putString("settings", next.toJson()).apply()
        }
    }
}

/**
 * Messages marked "просмотрено" on the "media for a period" screen. Local to this phone and used only there;
 * Telegram knows nothing of it.
 */
class DigestSeenStore(context: Context) {
    private val prefs = context.getSharedPreferences("digest_seen", Context.MODE_PRIVATE)
    private var seen: LinkedHashSet<String> = runCatching {
        val a = JSONArray(prefs.getString("seen", "[]"))
        (0 until a.length()).mapTo(LinkedHashSet()) { a.getString(it) }
    }.getOrDefault(LinkedHashSet())

    /** Bumped on every change, so the screen redraws. */
    val version = MutableStateFlow(0)

    private fun key(chatId: Long, messageId: Long) = "$chatId:$messageId"

    fun isSeen(chatId: Long, messageId: Long) = key(chatId, messageId) in seen

    fun setSeen(chatId: Long, messageIds: List<Long>, on: Boolean) {
        val next = LinkedHashSet(seen)
        for (id in messageIds) {
            val k = key(chatId, id)
            // Re-adding moves a mark to the end, so it is the last to be trimmed.
            next.remove(k)
            if (on) next.add(k)
        }
        seen = LinkedHashSet(trimmed(next.toList()))
        prefs.edit().putString("seen", JSONArray(seen.toList()).toString()).apply()
        version.value++
    }
}

/** Recently used emoji, newest first (24 at most). */
class RecentEmoji(context: Context) {
    private val prefs = context.getSharedPreferences("recent_emoji", Context.MODE_PRIVATE)
    val list = MutableStateFlow(
        runCatching { JSONArray(prefs.getString("list", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } } }
            .getOrDefault(emptyList()),
    )

    fun used(emoji: String) {
        val next = (listOf(emoji) + list.value.filter { it != emoji }).take(24)
        list.value = next
        prefs.edit().putString("list", JSONArray(next).toString()).apply()
    }
}
