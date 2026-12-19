package de.danil.zenchat.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.danil.zenchat.BuildConfig
import org.drinkless.tdlib.TdApi

private const val MY_TELEGRAM = "https://my.telegram.org/apps"

@Composable
private fun Screen(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(zen.bg).systemBarsPadding().imePadding()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("ZenChat", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = zen.text)
            content()
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, color = zen.muted, fontSize = 13.sp)

/** First run: asks for the user's own Telegram API credentials. Nothing is built into the app. */
@Composable
fun ApiSetupScreen(onSaved: () -> Unit) {
    val context = LocalContext.current
    // Keys from local.properties (a developer build) only fill the form in.
    var apiId by rememberSaveable { mutableStateOf(if (BuildConfig.TG_API_ID > 0) BuildConfig.TG_API_ID.toString() else "") }
    var apiHash by rememberSaveable { mutableStateOf(BuildConfig.TG_API_HASH) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val save = {
        error = app.credentials.save(apiId, apiHash)
        if (error == null) onSaved()
    }
    Screen {
        Text(
            buildAnnotatedString {
                append("Чтобы подключиться к Telegram, приложению нужны ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("ваши собственные ключи API") }
                append(" — api_id и api_hash. Это бесплатно и делается один раз, примерно за пару минут.")
            },
            color = zen.text,
        )
        Text("1. Откройте my.telegram.org/apps и войдите по номеру телефона. Код подтверждения придёт в Telegram (не по SMS).", color = zen.text)
        TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MY_TELEGRAM))) }) {
            Text("Открыть my.telegram.org/apps")
        }
        Text(
            "2. Откроется страница API development tools. Если приложения там ещё нет, заполните форму:\n" +
                "• App title — любое название, например «ZenChat»;\n" +
                "• Short name — латиницей, 5–32 символа, например «zenchat»;\n" +
                "• Platform — Android; остальные поля можно не заполнять.\n" +
                "Нажмите Create application.",
            color = zen.text,
        )
        Text("3. На странице появятся App api_id (число) и App api_hash (32 символа). Скопируйте их сюда.", color = zen.text)
        OutlinedTextField(
            apiId, { apiId = it }, label = { Text("App api_id") }, placeholder = { Text("1234567") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            apiHash, { apiHash = it }, label = { Text("App api_hash") }, placeholder = { Text("32 символа") }, singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, color = zen.error) }
        Button(onClick = save, enabled = apiId.isNotBlank() && apiHash.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text("Сохранить и продолжить")
        }
        Hint(
            "Ключи хранятся только на этом телефоне, во внутренней памяти приложения, и нигде не публикуются. " +
                "Не передавайте их другим людям: Telegram может заблокировать ключи, через которые нарушают правила.",
        )
    }
}

@Composable
fun AuthScreen() {
    val auth by store.auth.collectAsStateWithLifecycle()
    val authError by store.authError.collectAsStateWithLifecycle()
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    Screen {
        when (val a = auth) {
            null, is TdApi.AuthorizationStateWaitTdlibParameters, is TdApi.AuthorizationStateReady ->
                Text("Подключение…", color = zen.muted)
            is TdApi.AuthorizationStateWaitPhoneNumber ->
                Step("phone", "Номер телефона", "В международном формате, например +49…", "Получить код", KeyboardType.Phone, false, store::sendPhone)
            is TdApi.AuthorizationStateWaitCode ->
                Step("code", "Код", "Код придёт в Telegram на другом устройстве или по SMS", "Войти", KeyboardType.Number, false, store::sendCode)
            is TdApi.AuthorizationStateWaitPassword ->
                Step(
                    "password", "Облачный пароль",
                    if (!a.passwordHint.isNullOrEmpty()) "Подсказка: ${a.passwordHint}" else "Включена двухэтапная проверка",
                    "Войти", KeyboardType.Password, true, store::sendPassword,
                )
            is TdApi.AuthorizationStateLoggingOut, is TdApi.AuthorizationStateClosing, is TdApi.AuthorizationStateClosed ->
                Text("Выход…", color = zen.muted)
            else -> Text(
                "Этот способ входа пока не поддерживается (${a.javaClass.simpleName}). Войдите в аккаунт, который уже зарегистрирован в Telegram.",
                color = zen.text,
            )
        }
        authError?.let { Text(it, color = zen.error) }
        if (authError?.contains("API_ID") == true) Hint("Похоже, ключи API неверные.")
        TextButton(onClick = { confirmReset = true }) { Text("Ввести ключи API заново") }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            text = { Text("Ввести api_id и api_hash заново? Приложение перезапустится.") },
            confirmButton = { TextButton(onClick = { app.resetCredentials() }) { Text("Ввести заново") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun Step(key: String, label: String, hint: String, button: String, type: KeyboardType, password: Boolean, onSubmit: (String) -> Unit) {
    var value by rememberSaveable(key) { mutableStateOf("") }
    val submit = { if (value.isNotBlank()) onSubmit(value.trim()) }
    OutlinedTextField(
        value, { value = it }, label = { Text(label) }, singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        modifier = Modifier.fillMaxWidth(),
    )
    Hint(hint)
    Button(onClick = submit, enabled = value.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text(button) }
}
