package de.danil.zenchat.td

import android.content.Context

/** The user's own Telegram API keys (api_id, api_hash). Nothing is built into the app. */
data class Credentials(val apiId: Int, val apiHash: String)

/** Kept only on this phone, in the app's private storage. */
class CredentialsStore(context: Context) {
    private val prefs = context.getSharedPreferences("credentials", Context.MODE_PRIVATE)

    fun load(): Credentials? {
        val id = prefs.getInt("api_id", 0)
        val hash = prefs.getString("api_hash", null)
        return if (id > 0 && !hash.isNullOrBlank()) Credentials(id, hash) else null
    }

    /** Checks the format like the desktop app does; returns an error text or null when saved. */
    fun save(apiId: String, apiHash: String): String? {
        val id = apiId.trim().toIntOrNull()
        val hash = apiHash.trim().lowercase()
        if (id == null || id <= 0) return "api_id — это число, например 1234567"
        if (!Regex("^[0-9a-f]{32}$").matches(hash)) return "api_hash — это 32 символа из цифр и букв a–f"
        prefs.edit().putInt("api_id", id).putString("api_hash", hash).commit()
        return null
    }

    fun clear() {
        prefs.edit().clear().commit()
    }
}
