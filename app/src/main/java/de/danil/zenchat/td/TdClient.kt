package de.danil.zenchat.td

import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class TdException(val error: TdApi.Error) : Exception(error.message)

/** Thin coroutine wrapper over the TDLib Java client. A new client is made after logging out. */
class TdClient(private val onUpdate: (TdApi.Object) -> Unit) {

    @Volatile private var client: Client = create()

    private fun create(): Client = Client.create({ onUpdate(it) }, null, null)

    /** After logOut the old client is closed for good; a fresh one starts a new login. */
    fun recreate() {
        client = create()
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun <R : TdApi.Object> send(function: TdApi.Function<R>): R =
        suspendCancellableCoroutine { cont ->
            client.send(function) { result ->
                if (!cont.isActive) return@send
                if (result is TdApi.Error) cont.resumeWithException(TdException(result))
                else cont.resume(result as R)
            }
        }

    /** Fire-and-forget request; errors are ignored. */
    fun post(function: TdApi.Function<*>) = client.send(function) { }

    companion object {
        init {
            Client.execute(TdApi.SetLogVerbosityLevel(1))
        }
    }
}
