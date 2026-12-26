package de.danil.zenchat

import android.app.Application
import android.content.Intent
import de.danil.zenchat.core.ZenView
import de.danil.zenchat.data.DigestSeenStore
import de.danil.zenchat.data.RecentEmoji
import de.danil.zenchat.data.SettingsStore
import de.danil.zenchat.notify.Notifier
import de.danil.zenchat.td.CredentialsStore
import de.danil.zenchat.td.StorageCleaner
import de.danil.zenchat.td.TelegramStore
import de.danil.zenchat.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi

class ZenChatApp : Application() {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var settings: SettingsStore
        private set
    lateinit var store: TelegramStore
        private set
    lateinit var credentials: CredentialsStore
        private set
    lateinit var notifier: Notifier
        private set
    lateinit var seen: DigestSeenStore
        private set
    lateinit var recentEmoji: RecentEmoji
        private set
    lateinit var zen: ZenView
        private set
    lateinit var storage: StorageCleaner
        private set

    /**
     * "Active" = the app is on screen and in use. Only then it tells Telegram that the user is online, marks
     * messages as read and opens chats; in the background it stays invisible to contacts (presence.ts).
     */
    val active = MutableStateFlow(false)

    fun crashFile() = java.io.File(filesDir, "last_crash.txt")

    override fun onCreate() {
        super.onCreate()
        instance = this
        // A crash is written down and shown at the next start (there is no other way to see it without a computer).
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { crashFile().writeText("ZenChat ${BuildConfig.VERSION_NAME}\n${e.stackTraceToString()}") }
            previous?.uncaughtException(thread, e)
        }
        settings = SettingsStore(this)
        credentials = CredentialsStore(this)
        seen = DigestSeenStore(this)
        recentEmoji = RecentEmoji(this)
        store = TelegramStore(this, scope)
        zen = ZenView(store)
        storage = StorageCleaner(this, store, settings, scope)
        storage.start()
        notifier = Notifier(this, store, settings, { zen.preview(it, settings.value) }, { active.value })
        notifier.setup()
        credentials.load()?.let { boot(it) }
    }

    /** Starts TDLib once credentials exist; explicitly offline until the user actually looks at the app. */
    fun boot(creds: de.danil.zenchat.td.Credentials) {
        if (store.started) return
        store.start(creds)
        setOnline(false)
    }

    fun setActive(value: Boolean) {
        if (active.value == value) return
        active.value = value
        setOnline(value)
    }

    // TDLib's "online" option is what Telegram shows to contacts as "online" / "last seen".
    private fun setOnline(value: Boolean) = store.post(TdApi.SetOption("online", TdApi.OptionValueBoolean(value)))

    /** Forgets the API keys and restarts, so the setup screen shows again. */
    fun resetCredentials() {
        credentials.clear()
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        Runtime.getRuntime().exit(0)
    }

    companion object {
        lateinit var instance: ZenChatApp
            private set
    }
}
