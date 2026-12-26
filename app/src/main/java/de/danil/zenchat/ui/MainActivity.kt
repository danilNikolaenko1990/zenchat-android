package de.danil.zenchat.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.danil.zenchat.ZenChatApp

/** Where the app is: the chat list, a chat, the settings (and what lies over them). */
object Nav {
    var chatId by mutableLongStateOf(0L)
    var settingsOpen by mutableStateOf(false)
    /** What another app shares: the choice of chats for it lies over everything. */
    var share by mutableStateOf<Shared?>(null)

    /** Opens a chat from anywhere (a notification, a forward, a mention). */
    fun openChat(id: Long) {
        settingsOpen = false
        share = null
        Overlays.photo = null
        Overlays.video = null
        chatId = id
    }
}

class MainActivity : ComponentActivity() {

    private var resumed = false
    private var focused = false

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent, fresh = savedInstanceState == null)
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { ZenTheme { AppRoot() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent, fresh = true)
    }

    private fun handle(intent: Intent?, fresh: Boolean) {
        intent ?: return
        val id = intent.getLongExtra(EXTRA_CHAT_ID, 0L)
        if (id != 0L) {
            Nav.openChat(id)
            intent.removeExtra(EXTRA_CHAT_ID)
        }
        // Turned with the phone or reopened from the recent apps, the activity gets its old intent again.
        if (!fresh || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val shared = runCatching { sharedFrom(intent) }.getOrElse { Shared(emptyList(), "") } ?: return
        if (shared.uris.isEmpty() && shared.text.text.isEmpty()) {
            Toast.makeText(this, "Приложение не передало ничего, что можно отправить", Toast.LENGTH_LONG).show()
            return
        }
        Overlays.photo = null
        Overlays.video = null
        Nav.share = shared
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        update()
    }

    override fun onPause() {
        resumed = false
        update()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focused = hasFocus
        update()
    }

    /** Online and reading only while the app is on screen and in use (see ZenChatApp.active). */
    private fun update() = ZenChatApp.instance.setActive(resumed && focused)

    companion object {
        const val EXTRA_CHAT_ID = "chat_id"
    }
}
