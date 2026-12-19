package de.danil.zenchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.drinkless.tdlib.TdApi

@Composable
fun AppRoot() {
    CrashReport()
    var configured by remember { mutableStateOf(store.started) }
    if (!configured) {
        ApiSetupScreen(onSaved = {
            app.credentials.load()?.let { app.boot(it) }
            configured = true
        })
        return
    }
    val auth by store.auth.collectAsStateWithLifecycle()
    if (auth !is TdApi.AuthorizationStateReady) {
        AuthScreen()
        return
    }
    Box(Modifier.fillMaxSize().background(zen.side)) {
        val chatId = Nav.chatId
        AnimatedContent(
            targetState = chatId,
            transitionSpec = {
                if (targetState != 0L && initialState == 0L) slideInHorizontally { it } togetherWith fadeOut()
                else if (targetState == 0L) fadeIn() togetherWith slideOutHorizontally { it }
                else fadeIn() togetherWith fadeOut()
            },
            label = "screens",
        ) { id ->
            if (id == 0L) ChatListScreen() else ChatScreen(id)
        }
        if (Nav.settingsOpen) {
            BackHandler { Nav.settingsOpen = false }
            SettingsScreen(onClose = { Nav.settingsOpen = false })
        }
        OverlayHost()
    }
}

/** The last crash, if any: its text, to copy and send to the developer. Shown once. */
@Composable
private fun CrashReport() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var text by remember { mutableStateOf(runCatching { app.crashFile().takeIf { it.isFile }?.readText() }.getOrNull()) }
    val t = text ?: return
    fun close() {
        app.crashFile().delete()
        text = null
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = ::close,
        title = { androidx.compose.material3.Text("Приложение упало в прошлый раз") },
        text = {
            androidx.compose.foundation.layout.Column(
                androidx.compose.ui.Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            ) {
                androidx.compose.material3.Text("Скопируйте текст ошибки и пришлите его разработчику.", fontSize = 14.sp)
                androidx.compose.material3.Text(t, fontSize = 11.sp, lineHeight = 13.sp)
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { copyToClipboard(context, t); close() }) { androidx.compose.material3.Text("Копировать") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = ::close) { androidx.compose.material3.Text("Закрыть") } },
    )
}
