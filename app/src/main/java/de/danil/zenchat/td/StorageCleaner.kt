package de.danil.zenchat.td

import android.content.Context
import de.danil.zenchat.core.CacheUsage
import de.danil.zenchat.core.cacheUsage
import de.danil.zenchat.core.cleanupRequest
import de.danil.zenchat.core.clearAllRequest
import de.danil.zenchat.data.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File

/**
 * Keeps downloaded media within the limits from the settings, like Telegram's "Использование памяти": old files are
 * deleted from the phone (never from Telegram) soon after the start, then hourly, and after the limits change.
 */
class StorageCleaner(private val context: Context, private val store: TelegramStore, private val settings: SettingsStore, private val scope: CoroutineScope) {

    val usage = MutableStateFlow<CacheUsage?>(null)
    /** A deletion asked for by the user is under way. */
    val clearing = MutableStateFlow(false)

    /** One request at a time: TDLib drops a running cleanup when it is asked for the statistics. */
    private val lock = Mutex()

    fun start() {
        scope.launch {
            var first = true
            combine(store.auth, settings.state) { auth, s -> Triple(auth is TdApi.AuthorizationStateReady, s.cacheLimitMb, s.keepMediaDays) }
                .distinctUntilChanged()
                .collectLatest { (ready, limit, days) ->
                    if (!ready) return@collectLatest
                    // At the start there is more important work; later, wait until the slider comes to rest.
                    delay(if (first) 20_000 else 2_000)
                    first = false
                    while (true) {
                        tidy(limit, days)
                        delay(3600_000)
                    }
                }
        }
    }

    private suspend fun tidy(limitMb: Int, days: Int) = quietly {
        withContext(Dispatchers.IO) {
            Uploads.clean(context, everything = false)
            YouTube.clean(context, everything = false)
        }
        cleanupRequest(limitMb, days)?.let { publish(store.send(it)) }
    }

    /** Counts what is on the phone now (for the settings). */
    fun refresh() = scope.launch { quietly { publish(store.send(TdApi.GetStorageStatistics(0))) } }

    fun clearAll() = scope.launch {
        if (!clearing.compareAndSet(false, true)) return@launch
        try {
            quietly {
                withContext(Dispatchers.IO) {
                    Uploads.clean(context, everything = true)
                    YouTube.clean(context, everything = true)
                }
                publish(store.send(clearAllRequest()))
            }
        } finally {
            clearing.value = false
        }
    }

    private suspend fun publish(s: TdApi.StorageStatistics) {
        val own = withContext(Dispatchers.IO) { listOf(Uploads.dir(context), YouTube.dir(context)).sumOf(::sizeOf) }
        usage.value = cacheUsage(s).let { it.copy(media = it.media + own) }
    }

    private fun sizeOf(dir: File) = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Cleaning is housekeeping: when it fails (signing out, no space), the next run will do. */
    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            lock.withLock { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("ZenChat", "Cache cleanup failed", e)
        }
    }
}
